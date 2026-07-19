package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Instant;

/** Вычисляет трёхзначные Git-факты, не подменяя недоступность значением FALSE. */
@Component
public class WorkspaceGitFactInspector {

    private final WorkspaceGitCommandExecutor git;

    public WorkspaceGitFactInspector(WorkspaceGitCommandExecutor git) {
        this.git = git;
    }

    public WorkspaceGitFact uncommittedChanges(Path worktreeRoot, Path worktreePath, Instant observedAt) {
        WorkspaceGitCommandOutcome outcome = git.outcome(
            worktreeRoot,
            worktreePath,
            "status", "--porcelain=v1", "--untracked-files=all"
        );
        if (!outcome.usable()) {
            return unknown("GIT_STATUS_UNAVAILABLE", outcome, observedAt);
        }
        return WorkspaceGitFact.known(!outcome.stdout().isBlank(), "GIT_STATUS_OBSERVED", observedAt);
    }

    public WorkspaceGitFact unpushedCommits(Path worktreeRoot, Path worktreePath, Instant observedAt) {
        WorkspaceUpstreamObservation upstream = observeUpstream(worktreeRoot, worktreePath, observedAt);
        return unpushedCommits(worktreeRoot, worktreePath, observedAt, upstream);
    }

    public WorkspaceGitFact unpushedCommits(
        Path worktreeRoot,
        Path worktreePath,
        Instant observedAt,
        WorkspaceUpstreamObservation upstream
    ) {
        if (upstream.fact().status() != WorkspaceGitFactStatus.TRUE) {
            return upstream.fact();
        }
        WorkspaceGitCommandOutcome ahead = git.outcome(
            worktreeRoot,
            worktreePath,
            "rev-list", "--count", upstream.ref() + "..HEAD"
        );
        if (!ahead.usable()) {
            return unknown("UPSTREAM_COMPARISON_FAILED", ahead, observedAt);
        }
        try {
            long count = Long.parseLong(ahead.stdout().trim());
            return WorkspaceGitFact.known(count > 0, "UPSTREAM_COMPARISON_OBSERVED", observedAt);
        } catch (NumberFormatException error) {
            return WorkspaceGitFact.unknown(
                "UPSTREAM_COMPARISON_INVALID",
                git.sanitizedDetail(ahead),
                observedAt
            );
        }
    }

    public WorkspaceUpstreamObservation observeUpstream(
        Path worktreeRoot,
        Path worktreePath,
        Instant observedAt
    ) {
        WorkspaceGitCommandOutcome branch = git.outcome(
            worktreeRoot,
            worktreePath,
            "branch", "--show-current"
        );
        if (!branch.usable()) {
            return new WorkspaceUpstreamObservation(
                unknown("CURRENT_BRANCH_UNAVAILABLE", branch, observedAt),
                ""
            );
        }
        String branchName = branch.stdout().trim();
        if (branchName.isBlank()) {
            return new WorkspaceUpstreamObservation(
                WorkspaceGitFact.unknown("DETACHED_HEAD", "Current HEAD is not attached to a branch", observedAt),
                ""
            );
        }
        WorkspaceGitCommandOutcome upstream = git.outcome(
            worktreeRoot,
            worktreePath,
            "for-each-ref", "--format=%(refname)\t%(upstream:short)", "refs/heads/" + branchName
        );
        if (!upstream.usable()) {
            return new WorkspaceUpstreamObservation(unknown("UPSTREAM_QUERY_FAILED", upstream, observedAt), "");
        }
        String expectedRef = "refs/heads/" + branchName;
        String observedLine = upstream.stdout().lines()
            .filter(line -> line.startsWith(expectedRef + "\t"))
            .findFirst()
            .orElse("");
        if (observedLine.isBlank()) {
            return new WorkspaceUpstreamObservation(
                WorkspaceGitFact.unknown(
                    "UPSTREAM_QUERY_INCONSISTENT",
                    "Current branch disappeared while its upstream was being inspected",
                    observedAt
                ),
                ""
            );
        }
        String upstreamRef = observedLine.substring(expectedRef.length() + 1).trim();
        if (upstreamRef.isBlank()) {
            return new WorkspaceUpstreamObservation(
                WorkspaceGitFact.unknown(
                    "UPSTREAM_MISSING",
                    "Current branch has no configured upstream",
                    observedAt
                ),
                ""
            );
        }
        return new WorkspaceUpstreamObservation(
            WorkspaceGitFact.known(true, "UPSTREAM_OBSERVED", observedAt),
            upstreamRef
        );
    }

    private WorkspaceGitFact unknown(
        String reasonCode,
        WorkspaceGitCommandOutcome outcome,
        Instant observedAt
    ) {
        return WorkspaceGitFact.unknown(reasonCode, git.sanitizedDetail(outcome), observedAt);
    }
}
