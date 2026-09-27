package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable evaluator-only rerun operation and its per-source-row work items. */
public final class PushEvaluatorRerunContracts {

    private PushEvaluatorRerunContracts() {
    }

    public enum TargetKind { AUDIT }

    public enum Status { QUEUED, RUNNING, COMPLETED, PARTIAL, FAILED }

    public enum TargetStatus { READY, RUNNING, RETRY_WAIT, COMPLETED, FAILED }

    public record Target(TargetKind kind) {
        public Target {
            kind = Objects.requireNonNull(kind, "kind");
            if (kind != TargetKind.AUDIT) {
                throw new IllegalArgumentException("evaluator reruns require an AUDIT target");
            }
        }

        @Override
        public String toString() {
            return "Target[kind=" + kind + "]";
        }
    }

    /** Safe operation projection shared by POST replay and GET status. */
    public record Operation(
        UUID operationId,
        UUID sourceRunId,
        String evaluatorCode,
        Target target,
        Status status,
        int targetCount,
        int completedCount,
        int failedCount,
        UUID pinnedEvaluatorVersionId,
        Instant completedAt
    ) {
        public Operation {
            operationId = Objects.requireNonNull(operationId, "operationId");
            sourceRunId = Objects.requireNonNull(sourceRunId, "sourceRunId");
            evaluatorCode = PushEvaluatorRerunContracts.evaluatorCode(
                evaluatorCode
            );
            target = Objects.requireNonNull(target, "target");
            status = Objects.requireNonNull(status, "status");
            pinnedEvaluatorVersionId = Objects.requireNonNull(
                pinnedEvaluatorVersionId,
                "pinnedEvaluatorVersionId"
            );
            if (targetCount < 1 || completedCount < 0 || failedCount < 0
                || completedCount + failedCount > targetCount
                || (status == Status.COMPLETED
                    && completedCount != targetCount)
                || (status == Status.FAILED
                    && (completedCount + failedCount != targetCount
                        || failedCount != targetCount))
                || (status == Status.PARTIAL
                    && (completedCount + failedCount != targetCount
                        || completedCount == 0 || failedCount == 0))) {
                throw new IllegalArgumentException(
                    "evaluator rerun operation counters are inconsistent"
                );
            }
            if ((status == Status.COMPLETED || status == Status.PARTIAL
                || status == Status.FAILED) != (completedAt != null)) {
                throw new IllegalArgumentException(
                    "terminal evaluator rerun requires completion time"
                );
            }
        }
    }

    /** One fenced work item; text content is resolved only after the claim. */
    public record ClaimedTarget(
        UUID operationId,
        UUID targetId,
        UUID projectId,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID sourceRowEvaluationId,
        UUID contentRevisionId,
        String contentArtifactLocator,
        String contentHash,
        int rowNumber,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String definitionDigest,
        UUID approvalId,
        String configFingerprint,
        Instant retentionDeadline,
        int attemptNumber,
        String leaseOwner,
        UUID leaseToken,
        Instant leaseExpiresAt
    ) {
        public ClaimedTarget {
            operationId = Objects.requireNonNull(operationId, "operationId");
            targetId = Objects.requireNonNull(targetId, "targetId");
            projectId = Objects.requireNonNull(projectId, "projectId");
            sourceRunId = Objects.requireNonNull(sourceRunId, "sourceRunId");
            sourceRowId = Objects.requireNonNull(sourceRowId, "sourceRowId");
            sourceRowEvaluationId = Objects.requireNonNull(
                sourceRowEvaluationId,
                "sourceRowEvaluationId"
            );
            contentRevisionId = Objects.requireNonNull(
                contentRevisionId,
                "contentRevisionId"
            );
            contentArtifactLocator = required(
                contentArtifactLocator,
                "contentArtifactLocator",
                320
            );
            contentHash = hash(contentHash, "contentHash");
            if (rowNumber < 1 || attemptNumber < 1) {
                throw new IllegalArgumentException(
                    "rowNumber and attemptNumber must be positive"
                );
            }
            evaluatorCode = PushEvaluatorRerunContracts.evaluatorCode(
                evaluatorCode
            );
            evaluatorVersionId = Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "evaluatorVersion must be positive"
                );
            }
            definitionDigest = hash(definitionDigest, "definitionDigest");
            approvalId = Objects.requireNonNull(approvalId, "approvalId");
            configFingerprint = hash(configFingerprint, "configFingerprint");
            retentionDeadline = Objects.requireNonNull(
                retentionDeadline,
                "retentionDeadline"
            );
            leaseOwner = required(leaseOwner, "leaseOwner", 160);
            leaseToken = Objects.requireNonNull(leaseToken, "leaseToken");
            leaseExpiresAt = Objects.requireNonNull(
                leaseExpiresAt,
                "leaseExpiresAt"
            );
        }

        @Override
        public String toString() {
            return "ClaimedTarget[operationId=" + operationId
                + ", targetId=" + targetId + ", sourceRunId=" + sourceRunId
                + ", sourceRowId=" + sourceRowId
                + ", evaluatorCode=" + evaluatorCode
                + ", attemptNumber=" + attemptNumber
                + ", privateSource=[REDACTED]]";
        }
    }

    public record Result(EvaluatorResultEnvelope envelope, Instant completedAt) {
        public Result {
            envelope = Objects.requireNonNull(envelope, "envelope");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
        }
    }

    public record Retry(String failureCode, Duration delay, Instant occurredAt) {
        public Retry {
            failureCode = required(failureCode, "failureCode", 80);
            delay = Objects.requireNonNull(delay, "delay");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            if (delay.isNegative()) {
                throw new IllegalArgumentException("retry delay must not be negative");
            }
        }
    }

    public static String evaluatorCode(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{2,119}")) {
            throw new IllegalArgumentException("evaluatorCode is invalid");
        }
        return value;
    }

    private static String required(String value, String field, int max) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || normalized.isEmpty()
            || normalized.length() > max
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return value;
    }
}
