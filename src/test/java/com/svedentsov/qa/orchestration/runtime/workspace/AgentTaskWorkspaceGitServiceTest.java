package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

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
        AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties);

        assertThatThrownBy(() -> service.createWorkspace(UUID.randomUUID(), denied.toString(), "HEAD", "unsafe"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Repo root не входит");
    }

    @Test
    void createsDiffsAndCleansRealGitWorktree() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is required for worktree integration test");
        Path repo = Files.createDirectory(tempDir.resolve("repo"));
        run(repo, "git", "init");
        run(repo, "git", "config", "user.email", "codex@example.test");
        run(repo, "git", "config", "user.name", "Codex");
        Files.writeString(repo.resolve("README.md"), "initial\n");
        run(repo, "git", "add", "README.md");
        run(repo, "git", "commit", "-m", "initial");

        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repo.toString());
        properties.setTaskWorkspacesRoot(tempDir.resolve("worktrees").toString());
        AgentTaskWorkspaceGitService service = new AgentTaskWorkspaceGitService(properties);

        AgentTaskWorkspaceGitResult created = service.createWorkspace(UUID.randomUUID(), repo.toString(), "HEAD", "WT smoke");

        assertThat(Files.isDirectory(created.worktreePath())).isTrue();
        assertThat(created.branchName()).startsWith("agent/wt-");
        assertThat(created.lifecycle()).containsKeys("baseSync", "lock", "liveness", "includeList", "safeCleanupPolicy");
        assertThat(created.lifecycle().get("baseSync").toString()).contains("verified=true");
        assertThat(created.lifecycle().get("lock").toString()).contains("status=");
        assertThat(created.lifecycle().get("includeList").toString()).contains("src/test");

        Files.writeString(created.worktreePath().resolve("feature.txt"), "token=SECRET_VALUE\n");
        run(created.worktreePath(), "git", "add", "feature.txt");
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setRepoRoot(created.repoRoot().toString());
        workspace.setWorktreePath(created.worktreePath().toString());
        AgentTaskWorkspaceDiff diff = service.diff(workspace);

        assertThat(diff.changedFiles()).contains("feature.txt");
        assertThat(diff.unifiedDiff()).contains(AgentRuntimeRedactor.REDACTED).doesNotContain("SECRET_VALUE");

        run(created.worktreePath(), "git", "commit", "-m", "feature");
        service.cleanup(workspace);
        assertThat(Files.exists(created.worktreePath())).isFalse();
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
            throw new IllegalStateException("Command timed out: " + String.join(" ", command));
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(new String(process.getErrorStream().readAllBytes()));
        }
    }
}
