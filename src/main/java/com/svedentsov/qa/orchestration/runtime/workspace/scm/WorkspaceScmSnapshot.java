package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Воспроизводимый снимок SCM-фактов; хранится append-only после ORCH-404. */
public record WorkspaceScmSnapshot(
    UUID workspaceId,
    String repoRoot,
    String worktreePath,
    String baseCommit,
    String headCommit,
    String upstreamRef,
    WorkspaceGitFact upstreamConfigured,
    WorkspaceGitFact uncommittedChanges,
    WorkspaceGitFact unpushedCommits,
    String diffHash,
    String gitVersion,
    Instant observedAt,
    String snapshotHash
) {
    public WorkspaceScmSnapshot {
        observedAt = observedAt == null ? Instant.now() : observedAt;
        repoRoot = safe(repoRoot);
        worktreePath = safe(worktreePath);
        baseCommit = safe(baseCommit);
        headCommit = safe(headCommit);
        upstreamRef = safe(upstreamRef);
        upstreamConfigured = upstreamConfigured == null
            ? WorkspaceGitFact.unknown("NOT_OBSERVED", "", observedAt)
            : upstreamConfigured;
        uncommittedChanges = uncommittedChanges == null
            ? WorkspaceGitFact.unknown("NOT_OBSERVED", "", observedAt)
            : uncommittedChanges;
        unpushedCommits = unpushedCommits == null
            ? WorkspaceGitFact.unknown("NOT_OBSERVED", "", observedAt)
            : unpushedCommits;
        diffHash = safe(diffHash);
        gitVersion = safe(gitVersion);
        snapshotHash = safe(snapshotHash);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("workspaceId", workspaceId == null ? "" : workspaceId.toString());
        result.put("repoRoot", repoRoot);
        result.put("worktreePath", worktreePath);
        result.put("baseCommit", baseCommit);
        result.put("headCommit", headCommit);
        result.put("upstreamRef", upstreamRef);
        result.put("upstreamConfigured", upstreamConfigured.toMap());
        result.put("uncommittedChanges", uncommittedChanges.toMap());
        result.put("unpushedCommits", unpushedCommits.toMap());
        result.put("diffHash", diffHash);
        result.put("gitVersion", gitVersion);
        result.put("observedAt", observedAt.toString());
        result.put("snapshotHash", snapshotHash);
        return Map.copyOf(result);
    }

    /** Повторно вычисляет отпечаток из всех наблюдавшихся полей, не доверяя переданному отпечатку. */
    public String computedHash() {
        return sha256(canonical(
            workspaceId,
            repoRoot,
            worktreePath,
            baseCommit,
            headCommit,
            upstreamRef,
            upstreamConfigured.status(),
            upstreamConfigured.reasonCode(),
            upstreamConfigured.detail(),
            uncommittedChanges.status(),
            uncommittedChanges.reasonCode(),
            uncommittedChanges.detail(),
            unpushedCommits.status(),
            unpushedCommits.reasonCode(),
            unpushedCommits.detail(),
            diffHash,
            gitVersion,
            observedAt
        ));
    }

    public boolean hashMatches() {
        return snapshotHash.matches("^[0-9a-f]{64}$") && snapshotHash.equals(computedHash());
    }

    private static String canonical(Object... values) {
        StringBuilder value = new StringBuilder();
        for (Object item : values) {
            String part = item == null ? "" : String.valueOf(item);
            value.append(part.length()).append(':').append(part).append(';');
        }
        return value.toString();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
