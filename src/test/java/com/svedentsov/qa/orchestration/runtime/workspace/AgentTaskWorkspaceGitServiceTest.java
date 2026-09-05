package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitFact;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitFactStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshot;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskWorkspaceGitServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void rejectsRepositoryOutsideAllowedRootBeforeGitSideEffect() throws Exception {
        Path allowed = Files.createDirectory(tempDir.resolve("allowed"));
        Path denied = Files.createDirectory(tempDir.resolve("denied"));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(allowed.toString());
        properties.setTaskWorkspacesRoot(tempDir.resolve("worktrees").toString());
        try (AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties)) {
            assertThatThrownBy(() -> service.createWorkspace(UUID.randomUUID(), denied.toString(), "HEAD", "unsafe"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside canonical allowed roots");
        }
    }

    @Test
    void createsDiffsAndCleansRealGitWorktree() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is required for worktree integration test");
        Path repo = Files.createDirectory(tempDir.resolve("repo"));
        run(repo, "git", "init");
        run(repo, "git", "config", "user.email", "development-operator@example.test");
        run(repo, "git", "config", "user.name", "development-operator");
        Files.writeString(repo.resolve("README.md"), "initial\n");
        run(repo, "git", "add", "README.md");
        run(repo, "git", "commit", "-m", "initial");

        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repo.toString());
        properties.setTaskWorkspacesRoot(tempDir.resolve("worktrees").toString());
        try (AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties)) {
            UUID workspaceId = UUID.randomUUID();
            AtomicReference<AgentTaskWorkspaceGitResult> createdRef = new AtomicReference<>();
            StepVerifier.create(service.createWorkspaceAsync(workspaceId, repo.toString(), "HEAD", "WT smoke"))
                .assertNext(createdRef::set)
                .verifyComplete();
            AgentTaskWorkspaceGitResult created = createdRef.get();

            assertThat(Files.isDirectory(created.worktreePath())).isTrue();
            assertThat(created.branchName()).startsWith("agent/wt-");
            assertThat(created.lifecycle())
                .containsKeys("baseSync", "lock", "liveness", "includeList", "safeCleanupPolicy", "gitFacts");
            assertThat(created.lifecycle().get("baseSync").toString())
                .contains("verified=false")
                .contains("verificationStatus=LOCAL_ONLY")
                .contains("REMOTE_NOT_FETCHED");
            assertThat(created.lifecycle().get("lock").toString()).contains("verified=true");
            assertThat(created.lifecycle().get("includeList").toString()).contains("src/test");

            AgentTaskWorkspace workspace = workspace(workspaceId, created);
            assertThat(service.uncommittedChangesFact(workspace).status()).isEqualTo(WorkspaceGitFactStatus.FALSE);
            Files.writeString(created.worktreePath().resolve("feature.txt"), "token=SECRET_VALUE\n");
            run(created.worktreePath(), "git", "add", "feature.txt");
            AgentTaskWorkspaceDiff diff = service.diff(workspace);

            assertThat(diff.changedFiles()).contains("feature.txt");
            assertThat(diff.unifiedDiff()).contains(AgentRuntimeRedactor.REDACTED).doesNotContain("SECRET_VALUE");
            StepVerifier.create(service.uncommittedChangesFactAsync(workspace))
                .assertNext(fact -> assertThat(fact.status()).isEqualTo(WorkspaceGitFactStatus.TRUE))
                .verifyComplete();

            run(created.worktreePath(), "git", "commit", "-m", "feature");
            WorkspaceGitFact missingUpstream = service.unpushedCommitsFact(workspace);
            assertThat(missingUpstream.status()).isEqualTo(WorkspaceGitFactStatus.UNKNOWN);
            assertThat(missingUpstream.reasonCode()).isEqualTo("UPSTREAM_MISSING");
            assertThatThrownBy(() -> service.hasUnpushedCommits(workspace))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UNKNOWN");

            WorkspaceScmSnapshot snapshot = service.snapshot(workspace);
            assertThat(snapshot.workspaceId()).isEqualTo(workspaceId);
            assertThat(snapshot.snapshotHash()).matches("[0-9a-f]{64}");
            assertThat(snapshot.unpushedCommits().status()).isEqualTo(WorkspaceGitFactStatus.UNKNOWN);

            StepVerifier.create(service.cleanupAsync(workspace)).verifyComplete();
            assertThat(Files.exists(created.worktreePath())).isFalse();
        }
    }

    @Test
    void rejectsUnsafeBaseRefBeforeAddingWorktree() throws Exception {
        Path repo = Files.createDirectory(tempDir.resolve("unsafe-ref-repo"));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repo.toString());
        properties.setTaskWorkspacesRoot(tempDir.resolve("unsafe-ref-worktrees").toString());

        try (AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties)) {
            assertThatThrownBy(() -> service.createWorkspace(
                UUID.randomUUID(), repo.toString(), "--upload-pack=evil", "unsafe"
            )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsafe syntax");
            assertThat(Files.exists(tempDir.resolve("unsafe-ref-worktrees"))).isFalse();
        }
    }

    @Test
    void unavailableWorktreeFactDoesNotCollapseToFalse() throws Exception {
        Path repo = Files.createDirectory(tempDir.resolve("missing-worktree-repo"));
        Path worktreeRoot = tempDir.resolve("missing-worktree-root");
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repo.toString());
        properties.setTaskWorkspacesRoot(worktreeRoot.toString());
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setRepoRoot(repo.toString());
        workspace.setWorktreePath(worktreeRoot.resolve("absent").toString());

        try (AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties)) {
            WorkspaceGitFact fact = service.uncommittedChangesFact(workspace);

            assertThat(fact.status()).isEqualTo(WorkspaceGitFactStatus.UNKNOWN);
            assertThat(fact.reasonCode()).isEqualTo("WORKTREE_UNAVAILABLE");
            assertThatThrownBy(() -> service.hasUncommittedChanges(workspace))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UNKNOWN");
        }
    }

    private AgentTaskWorkspace workspace(UUID workspaceId, AgentTaskWorkspaceGitResult created) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setRepoRoot(created.repoRoot().toString());
        workspace.setWorktreePath(created.worktreePath().toString());
        workspace.setBaseRef(created.baseRef());
        return workspace;
    }

    private boolean gitAvailable() {
        try {
            run(tempDir, "git", "--version");
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void run(Path cwd, String... command) throws Exception {
        Process process = new ProcessBuilder(command)
                .directory(cwd.toFile())
                .start();
        boolean finished = process.waitFor(15, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            throw new IllegalStateException("Command timed out: " + String.join(" ", command));
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(
                new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8)
            );
        }
    }
}
