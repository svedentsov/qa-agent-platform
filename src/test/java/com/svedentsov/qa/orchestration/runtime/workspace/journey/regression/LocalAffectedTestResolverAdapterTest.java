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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalAffectedTestResolverAdapterTest {

    @TempDir Path tempDir;

    @Test
    void selectsExistingDirectTestAndUsesExistingTestsForUnknownAreaFallback() throws Exception {
        Path repositoryRoot = Files.createDirectory(tempDir.resolve("repository-root"));
        Path worktreeRoot = Files.createDirectory(tempDir.resolve("worktrees"));
        Path worktree = Files.createDirectory(worktreeRoot.resolve("j2-worktree"));
        Files.createDirectories(worktree.resolve("src/main/java/example"));
        Files.createDirectories(worktree.resolve("src/test/java/example"));
        Files.createDirectories(worktree.resolve("src/test/js/example"));
        Files.writeString(worktree.resolve("src/main/java/example/OrderService.java"), "class OrderService {}\n");
        Files.writeString(worktree.resolve("src/test/java/example/OrderServiceTest.java"), "class OrderServiceTest {}\n");
        Files.writeString(worktree.resolve("src/test/java/example/UnrelatedTest.java"), "class UnrelatedTest {}\n");
        Files.writeString(worktree.resolve("src/test/js/example/OrderServiceTest.js"), "test('order', () => {});\n");
        RevCommit head;
        try (Git git = Git.init().setDirectory(worktree.toFile()).call()) {
            git.getRepository().getConfig().setString("user", null, "name", "J2 Test");
            git.getRepository().getConfig().setString("user", null, "email", "j2@example.test");
            git.getRepository().getConfig().save();
            git.add().addFilepattern(".").call();
            head = git.commit().setMessage("head").call();
        }

        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setRepoRoot(repositoryRoot.toString());
        workspace.setWorktreePath(worktree.toString());
        AgentTaskWorkspaceRepository workspaces = mock(AgentTaskWorkspaceRepository.class);
        when(workspaces.findById(workspaceId)).thenReturn(Mono.just(workspace));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repositoryRoot.toString());
        properties.setTaskWorkspacesRoot(worktreeRoot.toString());
        AtomicInteger sequence = new AtomicInteger();
        LocalAffectedTestResolverAdapter adapter = new LocalAffectedTestResolverAdapter(
                workspaces, new WorkspaceCanonicalPathPolicy(properties),
                () -> Instant.parse("2026-07-12T17:00:00Z"),
                namespace -> UUID.nameUUIDFromBytes((namespace + sequence.incrementAndGet())
                        .getBytes(StandardCharsets.UTF_8)));
        DiffSnapshot snapshot = snapshot(workspaceId, repositoryRoot, head);
        ChangeImpact impact = impact(snapshot, true);

        StepVerifier.create(adapter.resolve(snapshot, impact))
                .assertNext(set -> {
                    assertThat(set.tests()).extracting(AffectedTest::testId)
                            .containsExactly("example.OrderServiceTest");
                    assertThat(set.tests().getFirst().reasons()).containsExactlyInAnyOrder(
                            SelectionReason.DIRECT_FILE_MAPPING, SelectionReason.RISK_FALLBACK);
                    assertThat(set.tests().getFirst().coveredUnknownAreaCodes())
                            .containsExactly("DYNAMIC", "REFLECTION");
                    assertThat(set.tests()).allSatisfy(test ->
                            assertThat(test.evidence()).allSatisfy(evidence -> assertThat(evidence.verified()).isTrue()));
                    assertThat(RegressionHashing.affectedTestSetHash(set)).isEqualTo(set.testSetHash());
                })
                .verifyComplete();
    }

    @Test
    void selectsChangedJvmTestItselfWithoutInventingFallback() throws Exception {
        Path repositoryRoot = Files.createDirectory(tempDir.resolve("self-repository-root"));
        Path worktreeRoot = Files.createDirectory(tempDir.resolve("self-worktrees"));
        Path worktree = Files.createDirectory(worktreeRoot.resolve("j2-worktree"));
        String changedPath = "src/test/java/example/OrderServiceTest.java";
        Files.createDirectories(worktree.resolve("src/test/java/example"));
        Files.writeString(worktree.resolve(changedPath), "class OrderServiceTest {}\n");
        RevCommit head;
        try (Git git = Git.init().setDirectory(worktree.toFile()).call()) {
            git.getRepository().getConfig().setString("user", null, "name", "J2 Test");
            git.getRepository().getConfig().setString("user", null, "email", "j2@example.test");
            git.getRepository().getConfig().save();
            git.add().addFilepattern(".").call();
            head = git.commit().setMessage("head").call();
        }

        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setRepoRoot(repositoryRoot.toString());
        workspace.setWorktreePath(worktree.toString());
        AgentTaskWorkspaceRepository workspaces = mock(AgentTaskWorkspaceRepository.class);
        when(workspaces.findById(workspaceId)).thenReturn(Mono.just(workspace));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repositoryRoot.toString());
        properties.setTaskWorkspacesRoot(worktreeRoot.toString());
        LocalAffectedTestResolverAdapter adapter = new LocalAffectedTestResolverAdapter(
                workspaces, new WorkspaceCanonicalPathPolicy(properties), Instant::now,
                namespace -> UUID.randomUUID());
        DiffSnapshot snapshot = snapshot(workspaceId, repositoryRoot, head, changedPath);
        ChangeImpact impact = impactForPath(snapshot, changedPath, false);

        StepVerifier.create(adapter.resolve(snapshot, impact))
                .assertNext(set -> {
                    assertThat(set.tests()).singleElement().satisfies(test -> {
                        assertThat(test.testId()).isEqualTo("example.OrderServiceTest");
                        assertThat(test.impactTargetIds()).containsExactly("test:changed");
                        assertThat(test.reasons()).containsExactly(SelectionReason.DIRECT_FILE_MAPPING);
                    });
                    assertThat(set.unknownAreas()).isEmpty();
                })
                .verifyComplete();
    }

    private DiffSnapshot snapshot(UUID workspaceId, Path repositoryRoot, RevCommit head) throws Exception {
        return snapshot(workspaceId, repositoryRoot, head,
                "src/main/java/example/OrderService.java");
    }

    private DiffSnapshot snapshot(
            UUID workspaceId,
            Path repositoryRoot,
            RevCommit head,
            String changedPath
    ) throws Exception {
        EvidenceRef evidence = RegressionTestFixtures.evidence(
                "scm-real", EvidenceKind.SCM_DIFF, RegressionTestFixtures.sha("diff"), EvidenceIntegrity.VERIFIED);
        DiffSnapshot unhashed = new DiffSnapshot(
                UUID.randomUUID(), workspaceId, repositoryRoot.toRealPath().toString().replace('\\', '/'),
                new CommitBinding("base", head.name()), new CommitBinding("head", head.name()), head.name(),
                RegressionTestFixtures.sha("diff"),
                List.of(new ChangedFile(changedPath, "", ChangeKind.MODIFIED,
                        RegressionTestFixtures.sha("patch"), 1, 0)),
                List.of(evidence), RegressionTestFixtures.NOW, "0".repeat(64));
        return new DiffSnapshot(unhashed.snapshotId(), unhashed.workspaceId(), unhashed.repositoryId(),
                unhashed.base(), unhashed.head(), unhashed.mergeBaseCommit(), unhashed.diffHash(),
                unhashed.changedFiles(), unhashed.evidence(), unhashed.observedAt(),
                RegressionHashing.diffSnapshotHash(unhashed));
    }

    private ChangeImpact impact(DiffSnapshot snapshot, boolean unknown) {
        ChangeImpact unhashed = new ChangeImpact(snapshot.snapshotHash(),
                List.of(new ImpactTarget("component:orders", ImpactKind.COMPONENT, RiskLevel.HIGH, 8_000,
                        List.of("src/main/java/example/OrderService.java"), snapshot.evidence())),
                unknown ? List.of(
                        new UnknownArea("DYNAMIC", "Dynamic link is unknown",
                                List.of("src/main/java/example/OrderService.java")),
                        new UnknownArea("REFLECTION", "Reflection link is unknown",
                                List.of("src/main/java/example/OrderService.java"))
                ) : List.of(),
                "0".repeat(64));
        return new ChangeImpact(unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
                RegressionHashing.impactHash(unhashed));
    }

    private ChangeImpact impactForPath(DiffSnapshot snapshot, String changedPath, boolean unknown) {
        ChangeImpact unhashed = new ChangeImpact(snapshot.snapshotHash(),
                List.of(new ImpactTarget("test:changed", ImpactKind.TEST_INFRASTRUCTURE,
                        RiskLevel.MEDIUM, 9_500, List.of(changedPath), snapshot.evidence())),
                unknown ? List.of(new UnknownArea("UNKNOWN", "Unknown propagation",
                        List.of(changedPath))) : List.of(), "0".repeat(64));
        return new ChangeImpact(unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
                RegressionHashing.impactHash(unhashed));
    }
}
