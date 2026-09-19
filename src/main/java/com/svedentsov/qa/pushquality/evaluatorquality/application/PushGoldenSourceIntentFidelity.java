package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable metadata for the human source-intent fidelity decision.  The
 * requested intent remains provenance only; this model stores the independent
 * decision and its exact source/provenance bindings, never source payload.
 */
public final class PushGoldenSourceIntentFidelity {
    public static final String FAILURE_CODE = "SOURCE_INTENT_FIDELITY_NOT_REACHED";
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );

    private PushGoldenSourceIntentFidelity() {
    }

    public enum Verdict {
        MATCH,
        MISMATCH,
        UNRESOLVED
    }

    public enum ReviewerRole {
        REVIEWER_A,
        REVIEWER_B
    }

    public record Scope(
        UUID projectId,
        UUID programId,
        UUID goldenDatasetId,
        String evaluatorCode,
        UUID waveId
    ) {
        public Scope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(programId, "programId");
            Objects.requireNonNull(goldenDatasetId, "goldenDatasetId");
            Objects.requireNonNull(waveId, "waveId");
            if (evaluatorCode == null
                || !EVALUATOR_CODE.matcher(evaluatorCode).matches()) {
                throw new IllegalArgumentException(
                    "evaluatorCode must be a canonical evaluator code"
                );
            }
        }
    }

    public record Observation(
        UUID id,
        Scope scope,
        UUID sourceItemId,
        UUID intentEventId,
        UUID observerUserId,
        ReviewerRole observerRole,
        Verdict verdict,
        String observedContentSha256,
        String evidenceHash,
        long expectedDatasetRevision,
        long expectedWaveRevision,
        Instant observedAt
    ) {
        public Observation {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(sourceItemId, "sourceItemId");
            Objects.requireNonNull(intentEventId, "intentEventId");
            Objects.requireNonNull(observerUserId, "observerUserId");
            Objects.requireNonNull(observerRole, "observerRole");
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(observedAt, "observedAt");
            requireSha256(observedContentSha256, "observedContentSha256");
            requireSha256(evidenceHash, "evidenceHash");
            requireRevision(expectedDatasetRevision, "expectedDatasetRevision");
            requireRevision(expectedWaveRevision, "expectedWaveRevision");
        }

        private static void requireSha256(String value, String field) {
            if (value == null || !SHA256.matcher(value).matches()) {
                throw new IllegalArgumentException(field + " must be lowercase SHA-256");
            }
        }

        private static void requireRevision(long value, String field) {
            if (value < 1) {
                throw new IllegalArgumentException(field + " must be positive");
            }
        }
    }

    public record Assessment(boolean passed) {
    }
}
