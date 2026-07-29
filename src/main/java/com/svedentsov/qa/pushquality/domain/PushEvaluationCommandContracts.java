package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Framework-free contracts for durable run commands.
 */
public final class PushEvaluationCommandContracts {

    private PushEvaluationCommandContracts() {
    }

    public enum CommandType {
        CANCEL,
        DELETE,
        DRAFT_EXPIRE,
        TECHNICAL_RETRY
    }

    public enum Disposition {
        APPLIED,
        REPLAYED
    }

    public record CancelRun(
            UUID projectId,
            UUID runId,
            String actorId,
            String reasonCode,
            Instant occurredAt
    ) {

        public CancelRun {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            actorId = actor(actorId);
            reasonCode = reason(reasonCode);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record ExpireDraft(
            UUID projectId,
            UUID runId,
            String actorId,
            Instant occurredAt
    ) {

        public ExpireDraft {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            actorId = actor(actorId);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record DeleteRun(
            UUID projectId,
            UUID runId,
            String actorId,
            Instant occurredAt
    ) {

        public DeleteRun {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            actorId = actor(actorId);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record RetryTechnicalFailure(
            UUID projectId,
            UUID runId,
            String actorId,
            String reasonCode,
            String idempotencyKeyHash,
            long operationGeneration,
            String requestFingerprint,
            Instant occurredAt
    ) {

        public RetryTechnicalFailure(
                UUID projectId,
                UUID runId,
                String actorId,
                String reasonCode,
                String idempotencyKeyHash,
                Instant occurredAt
        ) {
            this(
                    projectId,
                    runId,
                    actorId,
                    reasonCode,
                    idempotencyKeyHash,
                    0L,
                    PushOperationContracts.framedFingerprint(
                            "push-run-technical-retry-v1",
                            projectId.toString(),
                            runId.toString(),
                            reasonCode
                    ),
                    occurredAt
            );
        }

        public RetryTechnicalFailure {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            actorId = actor(actorId);
            reasonCode = reason(reasonCode);
            idempotencyKeyHash = hash(idempotencyKeyHash);
            generation(operationGeneration);
            requestFingerprint = hash(requestFingerprint);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record CommandResult(
            UUID projectId,
            UUID runId,
            CommandType commandType,
            RunStatus runStatus,
            String jobStatus,
            Integer checkpointRowNumber,
            String reasonCode,
            Instant occurredAt,
            Disposition disposition
    ) {

        public CommandResult {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(commandType, "commandType");
            Objects.requireNonNull(runStatus, "runStatus");
            jobStatus = normalized(jobStatus);
            if ((jobStatus == null) != (checkpointRowNumber == null)
                    || (checkpointRowNumber != null && checkpointRowNumber < 0)) {
                throw new IllegalArgumentException(
                        "jobStatus and non-negative checkpointRowNumber must be present together"
                );
            }
            reasonCode = reason(reasonCode);
            Objects.requireNonNull(occurredAt, "occurredAt");
            Objects.requireNonNull(disposition, "disposition");
        }

        public boolean replayed() {
            return disposition == Disposition.REPLAYED;
        }
    }

    private static String actor(String value) {
        String normalized = normalized(value);
        if (normalized == null
                || normalized.length() > 200
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("actorId is required, bounded and printable");
        }
        return normalized;
    }

    private static String reason(String value) {
        String normalized = normalized(value);
        if (normalized == null || !normalized.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException("reasonCode must be a bounded uppercase code");
        }
        return normalized;
    }

    private static String hash(String value) {
        String normalized = normalized(value);
        if (normalized == null || !normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    "idempotencyKeyHash must be a lowercase SHA-256 hash"
            );
        }
        return normalized;
    }

    private static void generation(long value) {
        if (value < 0 || value > 999_999_999L) {
            throw new IllegalArgumentException(
                    "operationGeneration must be within [0, 999999999]"
            );
        }
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

}
