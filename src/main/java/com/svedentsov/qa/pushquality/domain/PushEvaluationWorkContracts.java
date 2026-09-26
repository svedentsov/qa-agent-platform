package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

/**
 * Durable worker contracts. They intentionally carry no raw CSV content.
 */
public final class PushEvaluationWorkContracts {

    private PushEvaluationWorkContracts() {
    }

    public record ClaimedJob(
        UUID runId,
        UUID projectId,
        RunStatus runStatus,
        int checkpointRowNumber,
        int attemptCount,
        String leaseOwner,
        UUID leaseToken,
        Instant leaseExpiresAt,
        int profileVersion,
        Instant startedAt
    ) {

        public ClaimedJob {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runStatus, "runStatus");
            if (checkpointRowNumber < 0 || attemptCount < 1) {
                throw new IllegalArgumentException("invalid worker counters");
            }
            leaseOwner = required(leaseOwner, "leaseOwner", 160);
            Objects.requireNonNull(leaseToken, "leaseToken");
            Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
            if (profileVersion < 0) {
                throw new IllegalArgumentException(
                    "profileVersion cannot be negative"
                );
            }
        }

        public ClaimedJob(
            UUID runId,
            UUID projectId,
            RunStatus runStatus,
            int checkpointRowNumber,
            int attemptCount,
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt
        ) {
            this(
                runId,
                projectId,
                runStatus,
                checkpointRowNumber,
                attemptCount,
                leaseOwner,
                leaseToken,
                leaseExpiresAt,
                0,
                null
            );
        }
    }

    public record StageOutcome(
        int checkpointRowNumber,
        int totalRows,
        int processedRows,
        int partialFailureCount,
        Double totalScore,
        String verdict,
        String reasonCode,
        Map<String, Object> metadata,
        PushScoreSnapshotContracts.AuditScoreSnapshot scoreSnapshot
    ) {

        public StageOutcome {
            if (checkpointRowNumber < 0
                || totalRows < 0
                || processedRows < 0
                || processedRows > totalRows
                || partialFailureCount < 0
                || partialFailureCount > processedRows) {
                throw new IllegalArgumentException("invalid stage counters");
            }
            if (totalScore != null && (totalScore < 0 || totalScore > 100)) {
                throw new IllegalArgumentException("totalScore must be between 0 and 100");
            }
            verdict = normalizedCode(verdict);
            if (verdict != null
                && !java.util.Set.of("PASS", "WARN", "REVIEW", "BLOCK")
                .contains(verdict)) {
                throw new IllegalArgumentException("unsupported verdict");
            }
            reasonCode = requiredCode(reasonCode, "reasonCode", 80);
            metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
        }

        public StageOutcome(
            int checkpointRowNumber,
            int totalRows,
            int processedRows,
            int partialFailureCount,
            Double totalScore,
            String verdict,
            String reasonCode,
            Map<String, Object> metadata
        ) {
            this(
                checkpointRowNumber,
                totalRows,
                processedRows,
                partialFailureCount,
                totalScore,
                verdict,
                reasonCode,
                metadata,
                null
            );
        }

        public static StageOutcome progressed(
            int checkpointRowNumber,
            int totalRows,
            int processedRows,
            int partialFailureCount,
            String reasonCode
        ) {
            return new StageOutcome(
                checkpointRowNumber,
                totalRows,
                processedRows,
                partialFailureCount,
                null,
                null,
                reasonCode,
                Map.of(),
                null
            );
        }
    }

    public static final class StageFailure extends RuntimeException {

        private final String failureCode;
        private final boolean retryable;

        public StageFailure(String failureCode, boolean retryable) {
            super(requiredCode(failureCode, "failureCode", 80), null, false, false);
            this.failureCode = requiredCode(failureCode, "failureCode", 80);
            this.retryable = retryable;
        }

        public String failureCode() {
            return failureCode;
        }

        public boolean retryable() {
            return retryable;
        }
    }

    private static String required(String value, String name, int maximumLength) {
        String normalized = normalized(value);
        if (normalized == null || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return normalized;
    }

    private static String requiredCode(String value, String name, int maximumLength) {
        return required(value, name, maximumLength).toUpperCase();
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizedCode(String value) {
        String normalized = normalized(value);
        return normalized == null ? null : normalized.toUpperCase();
    }
}
