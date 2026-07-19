package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmScheduler;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

@Component
final class WorkspaceChangeSetScmResolver {

    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");

    private final AgentTaskWorkspaceRepository workspaces;
    private final WorkspaceCanonicalPathPolicy pathPolicy;
    private final WorkspaceGitCommandExecutor git;
    private final WorkspaceScmScheduler scheduler;
    private final OrchestrationTimeSource timeSource;

    WorkspaceChangeSetScmResolver(
            AgentTaskWorkspaceRepository workspaces,
            WorkspaceCanonicalPathPolicy pathPolicy,
            WorkspaceGitCommandExecutor git,
            WorkspaceScmScheduler scheduler,
            OrchestrationTimeSource timeSource
    ) {
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.pathPolicy = Objects.requireNonNull(pathPolicy, "pathPolicy");
        this.git = Objects.requireNonNull(git, "git");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    Mono<ResolvedChangeSet> resolve(WorkspaceChangeSetCaptureTaskEnvelope request) {
        Objects.requireNonNull(request, "request");
        return workspaces.findById(request.workspaceId())
                .switchIfEmpty(Mono.error(new WorkspaceChangeSetCaptureException(
                        "CONTEXT_CAPTURE_WORKSPACE_NOT_FOUND")))
                .flatMap(workspace -> scheduler.submit(() -> resolveBlocking(workspace, request)));
    }

    private ResolvedChangeSet resolveBlocking(
            AgentTaskWorkspace workspace,
            WorkspaceChangeSetCaptureTaskEnvelope request
    ) {
        try {
            Path repositoryRoot = pathPolicy.resolveRepositoryRoot(workspace.getRepoRoot());
            Path worktreeRoot = pathPolicy.existingWorktreeRoot(repositoryRoot);
            Path worktree = pathPolicy.resolveExistingWorktree(
                    repositoryRoot, workspace.getWorktreePath());
            String repositoryId = WorkspaceChangeSetCaptureHashing.repositoryId(
                    workspace.getRepoRoot());
            if (!repositoryId.equals(request.repositoryId())) {
                throw new WorkspaceChangeSetCaptureException(
                        "CONTEXT_CAPTURE_REPOSITORY_BINDING_MISMATCH");
            }
            String base = resolveCommit(worktreeRoot, worktree, request.baseRef(), "BASE");
            String head = resolveCommit(worktreeRoot, worktree, request.headRef(), "HEAD");
            String stableBase = resolveCommit(worktreeRoot, worktree, request.baseRef(), "BASE");
            String stableHead = resolveCommit(worktreeRoot, worktree, request.headRef(), "HEAD");
            if (!base.equals(stableBase) || !head.equals(stableHead)) {
                throw new WorkspaceChangeSetCaptureException(
                        "CONTEXT_CAPTURE_REF_MOVED_DURING_CAPTURE");
            }
            if (base.equals(head)) {
                throw new WorkspaceChangeSetCaptureException(
                        "CONTEXT_CAPTURE_COMMITS_IDENTICAL");
            }
            Instant observedAt = timeSource.now();
            return new ResolvedChangeSet(
                    repositoryId, request.baseRef(), base, request.headRef(), head,
                    observedAt, WorkspaceChangeSetCaptureHashing.evidenceHash(
                    request.inputHash(), base, head, observedAt));
        } catch (WorkspaceChangeSetCaptureException error) {
            throw error;
        } catch (Exception error) {
            throw new WorkspaceChangeSetCaptureException(
                    "CONTEXT_CAPTURE_SCM_UNAVAILABLE", error);
        }
    }

    private String resolveCommit(
            Path worktreeRoot,
            Path worktree,
            String ref,
            String label
    ) {
        try {
            String commit = git.text(
                    worktreeRoot, worktree,
                    "rev-parse", "--verify", "--end-of-options", ref + "^{commit}")
                    .trim().toLowerCase(Locale.ROOT);
            if (!COMMIT.matcher(commit).matches()) {
                throw new WorkspaceChangeSetCaptureException(
                        "CONTEXT_CAPTURE_" + label + "_COMMIT_INVALID");
            }
            return commit;
        } catch (WorkspaceChangeSetCaptureException error) {
            throw error;
        } catch (Exception error) {
            throw new WorkspaceChangeSetCaptureException(
                    "CONTEXT_CAPTURE_" + label + "_REF_UNRESOLVED", error);
        }
    }

    record ResolvedChangeSet(
            String repositoryId,
            String baseRef,
            String baseCommit,
            String headRef,
            String headCommit,
            Instant observedAt,
            String evidenceHash
    ) {
    }
}
