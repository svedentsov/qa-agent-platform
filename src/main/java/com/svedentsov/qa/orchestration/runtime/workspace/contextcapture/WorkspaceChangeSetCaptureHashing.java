package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/** Hashes the same length-prefixed coordinates as migration V387. */
public final class WorkspaceChangeSetCaptureHashing {

    private static final String EVIDENCE_SCHEMA = "qa-change-set-evidence-v1";

    private WorkspaceChangeSetCaptureHashing() {
    }

    public static String repositoryId(String repositoryRoot) {
        String normalized = required(repositoryRoot, "repositoryRoot").replace('\\', '/');
        return "local:" + sha256(normalized);
    }

    public static String evidenceHash(
            String inputHash,
            String baseCommit,
            String headCommit,
            Instant observedAt
    ) {
        return evidenceHash(inputHash, baseCommit, headCommit,
                Objects.requireNonNull(observedAt, "observedAt").toString());
    }

    public static String evidenceHash(
            String inputHash,
            String baseCommit,
            String headCommit,
            String observedAt
    ) {
        return sha256(canonical(EVIDENCE_SCHEMA)
                + canonical(required(inputHash, "inputHash"))
                + canonical(required(baseCommit, "baseCommit"))
                + canonical(required(headCommit, "headCommit"))
                + canonical(required(observedAt, "observedAt")));
    }

    private static String canonical(String value) {
        return value.length() + ":" + value + ";";
    }

    private static String required(String value, String field) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is required");
        }
        return result;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
