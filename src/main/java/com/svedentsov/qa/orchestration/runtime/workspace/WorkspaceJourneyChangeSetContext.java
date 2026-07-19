package com.svedentsov.qa.orchestration.runtime.workspace;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Exact, immutable J2 input selected by the user before a workspace run is created. */
record WorkspaceJourneyChangeSetContext(
        String repositoryId,
        String baseRef,
        String baseCommit,
        String headRef,
        String headCommit,
        Instant observedAt,
        String evidenceHash
) {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,255}");
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,254}");
    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    WorkspaceJourneyChangeSetContext {
        repositoryId = token(repositoryId, "repositoryId");
        baseRef = ref(baseRef, "baseRef");
        headRef = ref(headRef, "headRef");
        baseCommit = commit(baseCommit, "baseCommit");
        headCommit = commit(headCommit, "headCommit");
        observedAt = Objects.requireNonNull(observedAt, "observedAt");
        evidenceHash = hash(evidenceHash, "evidenceHash");
        if (baseCommit.equals(headCommit)) {
            throw new IllegalArgumentException("J2 change set must contain two different commits");
        }
    }

    private static String token(String value, String field) {
        String result = required(value, field, 256);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return result;
    }

    private static String ref(String value, String field) {
        String result = required(value, field, 255);
        if (!REF.matcher(result).matches()
                || result.startsWith("-")
                || result.contains("..")
                || result.contains("//")
                || result.endsWith("/")
                || result.endsWith(".")
                || result.toLowerCase(Locale.ROOT).endsWith(".lock")) {
            throw new IllegalArgumentException(field + " is not a safe Git reference");
        }
        return result;
    }

    private static String commit(String value, String field) {
        String result = required(value, field, 64).toLowerCase(Locale.ROOT);
        if (!COMMIT.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " must be a full Git commit hash");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = required(value, field, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String required(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
