package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalWorkspaceRegressionScmAdapterTest {

    @TempDir
    Path tempDir;

    @Test
    void freezesExactCommitsAndRejectsMovedRef() throws Exception {
        Path repositoryRoot = Files.createDirectory(tempDir.resolve("repository-root"));
        Path worktreeRoot = Files.createDirectory(tempDir.resolve("worktrees"));
        Path worktree = Files.createDirectory(worktreeRoot.resolve("j2-worktree"));
        RevCommit base;
        RevCommit head;
        try (Git git = Git.init().setDirectory(worktree.toFile()).call()) {
            git.getRepository().getConfig().setString("user", null, "name", "J2 Test");
            git.getRepository().getConfig().setString("user", null, "email", "j2@example.test");
            git.getRepository().getConfig().save();
            Files.writeString(worktree.resolve("service.txt"), "base\n", StandardCharsets.UTF_8);
            git.add().addFilepattern("service.txt").call();
            base = git.commit().setMessage("base").call();
            git.branchCreate().setName("verified-base").setStartPoint(base).call();
            Files.writeString(worktree.resolve("service.txt"), "base\nhead\n", StandardCharsets.UTF_8);
            git.add().addFilepattern("service.txt").call();
            head = git.commit().setMessage("head").call();
            git.branchCreate().setName("verified-head").setStartPoint(head).call();
        }

        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setRepoRoot(repositoryRoot.toString());
        workspace.setWorktreePath(worktree.toString());
        AgentTaskWorkspaceRepository repository = mock(AgentTaskWorkspaceRepository.class);
        when(repository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repositoryRoot.toString());
        properties.setTaskWorkspacesRoot(worktreeRoot.toString());
        AtomicInteger sequence = new AtomicInteger();
        LocalWorkspaceRegressionScmAdapter adapter = new LocalWorkspaceRegressionScmAdapter(
                repository,
                new WorkspaceCanonicalPathPolicy(properties),
                () -> Instant.parse("2026-07-12T16:10:00Z"),
                namespace -> UUID.nameUUIDFromBytes(
                        (namespace + sequence.incrementAndGet()).getBytes(StandardCharsets.UTF_8)));
        String repositoryId = repositoryRoot.toRealPath().toString().replace('\\', '/');
        RegressionContracts.ScmDiffRequest request = new RegressionContracts.ScmDiffRequest(
                workspaceId, repositoryId, "verified-base", base.name(),
                "verified-head", head.name(), "e".repeat(64),
                Instant.parse("2026-07-12T16:09:00Z"));

        StepVerifier.create(adapter.freeze(request))
                .assertNext(snapshot -> {
                    assertThat(snapshot.base().commitHash()).isEqualTo(base.name());
                    assertThat(snapshot.head().commitHash()).isEqualTo(head.name());
                    assertThat(snapshot.changedFiles()).singleElement().satisfies(file -> {
                        assertThat(file.path()).isEqualTo("service.txt");
                        assertThat(file.additions()).isEqualTo(1);
                        assertThat(file.deletions()).isZero();
                    });
                    assertThat(RegressionHashing.diffSnapshotHash(snapshot))
                            .isEqualTo(snapshot.snapshotHash());
                    assertThat(snapshot.observedAt())
                            .isEqualTo(Instant.parse("2026-07-12T16:10:00Z"));
                    assertThat(snapshot.evidence()).hasSize(2).allSatisfy(evidence -> {
                        assertThat(evidence.verified()).isTrue();
                        assertThat(evidence.observedAt())
                                .isEqualTo(Instant.parse("2026-07-12T16:10:00Z"));
                    });
                    assertThat(snapshot.evidence()).anySatisfy(evidence -> {
                        assertThat(evidence.kind()).isEqualTo(RegressionContracts.EvidenceKind.SCM_DIFF);
                        assertThat(evidence.contentHash()).isEqualTo(snapshot.diffHash());
                    });
                })
                .verifyComplete();

        RegressionContracts.ScmDiffRequest moved = new RegressionContracts.ScmDiffRequest(
                workspaceId, repositoryId, "verified-base", head.name(),
                "verified-head", base.name(), "e".repeat(64),
                Instant.parse("2026-07-12T16:09:00Z"));
        StepVerifier.create(adapter.freeze(moved))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("J2_BASE_REF_MOVED"))
                .verify();
    }
}
