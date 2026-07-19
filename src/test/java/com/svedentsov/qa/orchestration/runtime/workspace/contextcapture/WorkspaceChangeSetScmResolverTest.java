package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.AgentTaskWorkspaceScmProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceProcessRunner;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmScheduler;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceChangeSetScmResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void resolvesTwoStableRefsToExactFullCommitsInARealRepository() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is required");
        RepositoryFixture fixture = repository();
        AgentTaskWorkspace workspace = workspace(fixture.path());
        AgentTaskWorkspaceRepository repository = mock(AgentTaskWorkspaceRepository.class);
        when(repository.findById(workspace.getId())).thenReturn(Mono.just(workspace));

        try (WorkspaceScmScheduler scheduler = scheduler()) {
            WorkspaceChangeSetScmResolver resolver = resolver(repository, fixture.path(), scheduler);
            WorkspaceChangeSetCaptureTaskEnvelope envelope = envelope(
                    workspace, "base", "HEAD", "f".repeat(64));

            StepVerifier.create(resolver.resolve(envelope))
                    .assertNext(resolved -> {
                        assertThat(resolved.baseCommit()).isEqualTo(fixture.baseCommit());
                        assertThat(resolved.headCommit()).isEqualTo(fixture.headCommit());
                        assertThat(resolved.repositoryId())
                                .isEqualTo(WorkspaceChangeSetCaptureHashing.repositoryId(
                                        fixture.path().toString()));
                        assertThat(resolved.evidenceHash()).isEqualTo(
                                WorkspaceChangeSetCaptureHashing.evidenceHash(
                                        envelope.inputHash(), fixture.baseCommit(),
                                        fixture.headCommit(), resolved.observedAt()));
                    })
                    .verifyComplete();
        }
    }

    @Test
    void refusesTwoDifferentRefsThatResolveToTheSameCommit() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is required");
        RepositoryFixture fixture = repository();
        AgentTaskWorkspace workspace = workspace(fixture.path());
        AgentTaskWorkspaceRepository repository = mock(AgentTaskWorkspaceRepository.class);
        when(repository.findById(workspace.getId())).thenReturn(Mono.just(workspace));

        try (WorkspaceScmScheduler scheduler = scheduler()) {
            WorkspaceChangeSetScmResolver resolver = resolver(repository, fixture.path(), scheduler);
            StepVerifier.create(resolver.resolve(envelope(
                            workspace, "base", "refs/tags/base", "a".repeat(64))))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(WorkspaceChangeSetCaptureException.class)
                            .hasMessage("CONTEXT_CAPTURE_COMMITS_IDENTICAL"))
                    .verify();
        }
    }

    private WorkspaceChangeSetScmResolver resolver(
            AgentTaskWorkspaceRepository repository,
            Path allowedRoot,
            WorkspaceScmScheduler scheduler
    ) {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setTaskWorkspacesAllowedRepositoryRoots(allowedRoot.toString());
        workflow.setTaskWorkspacesRoot(allowedRoot.toString());
        AgentTaskWorkspaceScmProperties scm = new AgentTaskWorkspaceScmProperties();
        WorkspaceCanonicalPathPolicy paths = new WorkspaceCanonicalPathPolicy(workflow);
        WorkspaceGitCommandExecutor git = new WorkspaceGitCommandExecutor(
                scm, paths, new WorkspaceProcessRunner(scm));
        return new WorkspaceChangeSetScmResolver(
                repository, paths, git, scheduler,
                () -> Instant.parse("2026-07-13T10:15:30Z"));
    }

    private WorkspaceScmScheduler scheduler() {
        return new WorkspaceScmScheduler(new AgentTaskWorkspaceScmProperties());
    }

    private WorkspaceChangeSetCaptureTaskEnvelope envelope(
            AgentTaskWorkspace workspace,
            String baseRef,
            String headRef,
            String inputHash
    ) {
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        return new WorkspaceChangeSetCaptureTaskEnvelope(
                UUID.randomUUID(), workspace.getId(), UUID.randomUUID(), UUID.randomUUID(),
                inputHash,
                WorkspaceChangeSetCaptureHashing.repositoryId(workspace.getRepoRoot()),
                baseRef, headRef, "qa-user",
                new AssistantScope("tenant-a", projectId, sessionId, workspace.getId()));
    }

    private AgentTaskWorkspace workspace(Path repository) {
        AgentTaskWorkspace result = new AgentTaskWorkspace();
        result.setId(UUID.randomUUID());
        result.setRepoRoot(repository.toString());
        result.setWorktreePath(repository.toString());
        return result;
    }

    private RepositoryFixture repository() throws Exception {
        Path repository = Files.createDirectory(tempDir.resolve("repo"));
        run(repository, "git", "init");
        run(repository, "git", "config", "user.email", "qa@example.test");
        run(repository, "git", "config", "user.name", "QA");
        Files.writeString(repository.resolve("case.txt"), "base\n");
        run(repository, "git", "add", "case.txt");
        run(repository, "git", "commit", "-m", "base");
        String base = output(repository, "git", "rev-parse", "HEAD").trim();
        run(repository, "git", "tag", "base", base);
        Files.writeString(repository.resolve("case.txt"), "head\n");
        run(repository, "git", "commit", "-am", "head");
        String head = output(repository, "git", "rev-parse", "HEAD").trim();
        return new RepositoryFixture(repository.toRealPath(), base, head);
    }

    private boolean gitAvailable() {
        try {
            run(tempDir, "git", "--version");
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void run(Path directory, String... command) throws Exception {
        Process process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .start();
        if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
            process.destroyForcibly();
            throw new IllegalStateException(new String(process.getInputStream().readAllBytes()));
        }
    }

    private static String output(Path directory, String... command) throws Exception {
        Process process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .start();
        if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
            process.destroyForcibly();
            throw new IllegalStateException("Git command failed");
        }
        return new String(process.getInputStream().readAllBytes());
    }

    private record RepositoryFixture(Path path, String baseCommit, String headCommit) {
    }
}
