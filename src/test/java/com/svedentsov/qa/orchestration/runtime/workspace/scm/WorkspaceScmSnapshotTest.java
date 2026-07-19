package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceScmSnapshotTest {

    @Test
    void recomputesHashAndDetectsFieldTampering() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        WorkspaceGitFact upstream = WorkspaceGitFact.known(true, "UPSTREAM_FOUND", observedAt);
        WorkspaceGitFact clean = WorkspaceGitFact.known(false, "WORKTREE_CLEAN", observedAt);
        WorkspaceGitFact pushed = WorkspaceGitFact.known(false, "ALL_COMMITS_PUSHED", observedAt);
        WorkspaceScmSnapshot draft = new WorkspaceScmSnapshot(
            UUID.randomUUID(),
            "C:/repo",
            "C:/repo/worktree",
            "a".repeat(40),
            "b".repeat(40),
            "origin/main",
            upstream,
            clean,
            pushed,
            "c".repeat(64),
            "git version 2.50.0",
            observedAt,
            ""
        );
        WorkspaceScmSnapshot valid = copyWith(draft, draft.computedHash(), draft.headCommit());
        WorkspaceScmSnapshot tampered = copyWith(valid, valid.snapshotHash(), "d".repeat(40));

        assertThat(valid.hashMatches()).isTrue();
        assertThat(tampered.hashMatches()).isFalse();
    }

    private WorkspaceScmSnapshot copyWith(
        WorkspaceScmSnapshot source,
        String hash,
        String headCommit
    ) {
        return new WorkspaceScmSnapshot(
            source.workspaceId(), source.repoRoot(), source.worktreePath(), source.baseCommit(), headCommit,
            source.upstreamRef(), source.upstreamConfigured(), source.uncommittedChanges(), source.unpushedCommits(),
            source.diffHash(), source.gitVersion(), source.observedAt(), hash
        );
    }
}
