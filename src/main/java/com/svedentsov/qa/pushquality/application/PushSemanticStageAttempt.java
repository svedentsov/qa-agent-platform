package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot of one inference attempt for one immutable stage input.
 */
public record PushSemanticStageAttempt(
    UUID attemptId,
    UUID semanticBatchId,
    UUID semanticExecutionId,
    UUID rowEvaluationId,
    SemanticTaskType taskType,
    String candidateRef,
    UUID evaluatorVersionId,
    int attemptNumber,
    AttemptStatus status,
    String modelFingerprint,
    String promptVersion,
    String rubricVersion,
    String outputSchemaVersion,
    String inputFingerprint,
    String outputFingerprint,
    FailureReason failureReason,
    int inputTokens,
    int outputTokens,
    long latencyMillis,
    Instant startedAt,
    Instant completedAt
) {

    public PushSemanticStageAttempt {
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(semanticBatchId, "semanticBatchId");
        Objects.requireNonNull(
            semanticExecutionId,
            "semanticExecutionId"
        );
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        taskType = Objects.requireNonNull(taskType, "taskType");
        boolean candidateRequired =
            taskType == SemanticTaskType.FINDING_VERIFY;
        if (candidateRequired != (candidateRef != null)) {
            throw new IllegalArgumentException(
                "semantic attempt candidate binding is invalid"
            );
        }
        if (candidateRef != null) {
            reference(candidateRef, "candidateRef");
        }
        if (taskType != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && evaluatorVersionId != null) {
            throw new IllegalArgumentException(
                "semantic attempt evaluator binding is invalid"
            );
        }
        if (attemptNumber < 1
            || attemptNumber > PushSemanticRetryPolicy.MAX_ATTEMPTS) {
            throw new IllegalArgumentException(
                "semantic attempts are limited to initial plus two retries"
            );
        }
        status = Objects.requireNonNull(status, "status");
        hash(modelFingerprint, "modelFingerprint");
        version(promptVersion, "promptVersion");
        version(rubricVersion, "rubricVersion");
        version(outputSchemaVersion, "outputSchemaVersion");
        hash(inputFingerprint, "inputFingerprint");
        if (outputFingerprint != null) {
            hash(outputFingerprint, "outputFingerprint");
        }
        if (inputTokens < 0
            || outputTokens < 0
            || latencyMillis < 0) {
            throw new IllegalArgumentException(
                "semantic attempt counters cannot be negative"
            );
        }
        Objects.requireNonNull(startedAt, "startedAt");
        boolean terminal = status.terminal();
        if (terminal != (completedAt != null)
            || completedAt != null
            && completedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException(
                "semantic attempt timestamps are inconsistent"
            );
        }
        if (status == AttemptStatus.COMPLETED) {
            if (outputFingerprint == null || failureReason != null) {
                throw new IllegalArgumentException(
                    "completed semantic attempt requires output only"
                );
            }
        } else if (status == AttemptStatus.ABSTAINED) {
            if (outputFingerprint == null
                || failureReason != FailureReason.MODEL_ABSTAINED) {
                throw new IllegalArgumentException(
                    "abstained semantic attempt is inconsistent"
                );
            }
        } else if (terminal
            && (failureReason == null || outputFingerprint != null)) {
            throw new IllegalArgumentException(
                "failed semantic attempt requires one bounded reason"
            );
        } else if (!terminal
            && (failureReason != null || outputFingerprint != null
            || inputTokens != 0 || outputTokens != 0
            || latencyMillis != 0)) {
            throw new IllegalArgumentException(
                "active semantic attempt cannot carry a result"
            );
        }
    }

    /**
     * Compatibility constructor for historical attempts created before the
     * exact evaluator-version identity became durable in V753.
     */
    public PushSemanticStageAttempt(
        UUID attemptId,
        UUID semanticBatchId,
        UUID semanticExecutionId,
        UUID rowEvaluationId,
        SemanticTaskType taskType,
        String candidateRef,
        int attemptNumber,
        AttemptStatus status,
        String modelFingerprint,
        String promptVersion,
        String rubricVersion,
        String outputSchemaVersion,
        String inputFingerprint,
        String outputFingerprint,
        FailureReason failureReason,
        int inputTokens,
        int outputTokens,
        long latencyMillis,
        Instant startedAt,
        Instant completedAt
    ) {
        this(
            attemptId, semanticBatchId, semanticExecutionId,
            rowEvaluationId, taskType, candidateRef, null,
            attemptNumber, status, modelFingerprint, promptVersion,
            rubricVersion, outputSchemaVersion, inputFingerprint,
            outputFingerprint, failureReason, inputTokens, outputTokens,
            latencyMillis, startedAt, completedAt
        );
    }

    public static PushSemanticStageAttempt queued(
        UUID semanticBatchId,
        UUID semanticExecutionId,
        UUID rowEvaluationId,
        SemanticTaskType taskType,
        String candidateRef,
        int attemptNumber,
        String modelFingerprint,
        PushSemanticBatchVersions versions,
        String inputFingerprint,
        Instant queuedAt
    ) {
        Objects.requireNonNull(versions, "versions");
        UUID attemptId = PushStableIds.forFact(
            semanticBatchId,
            "semantic-retry-v1",
            semanticExecutionId + ":" + inputFingerprint
                + ":" + attemptNumber
        );
        return new PushSemanticStageAttempt(
            attemptId,
            semanticBatchId,
            semanticExecutionId,
            rowEvaluationId,
            taskType,
            candidateRef,
            null,
            attemptNumber,
            AttemptStatus.QUEUED,
            modelFingerprint,
            versions.promptVersion(),
            versions.rubricVersion(),
            versions.outputSchemaVersion(),
            inputFingerprint,
            null,
            null,
            0,
            0,
            0,
            queuedAt,
            null
        );
    }

    public PushSemanticStageAttempt start(Instant now) {
        if (status != AttemptStatus.QUEUED
            || Objects.requireNonNull(now, "now").isBefore(startedAt)) {
            throw transitionRejected();
        }
        return copy(
            AttemptStatus.RUNNING,
            null,
            null,
            0,
            0,
            0,
            now,
            null
        );
    }

    public PushSemanticStageAttempt complete(
        AttemptStatus terminalStatus,
        String terminalOutputFingerprint,
        FailureReason terminalFailure,
        int actualInputTokens,
        int actualOutputTokens,
        Instant now
    ) {
        Objects.requireNonNull(terminalStatus, "terminalStatus");
        Instant completed = Objects.requireNonNull(now, "now");
        if (status != AttemptStatus.RUNNING
            || !terminalStatus.terminal()
            || completed.isBefore(startedAt)) {
            throw transitionRejected();
        }
        return copy(
            terminalStatus,
            terminalOutputFingerprint,
            terminalFailure,
            actualInputTokens,
            actualOutputTokens,
            Duration.between(startedAt, completed).toMillis(),
            startedAt,
            completed
        );
    }

    public boolean sameImmutableIdentity(
        PushSemanticStageAttempt other
    ) {
        return other != null
            && attemptId.equals(other.attemptId)
            && semanticBatchId.equals(other.semanticBatchId)
            && semanticExecutionId.equals(other.semanticExecutionId)
            && rowEvaluationId.equals(other.rowEvaluationId)
            && taskType == other.taskType
            && Objects.equals(candidateRef, other.candidateRef)
            && Objects.equals(evaluatorVersionId, other.evaluatorVersionId)
            && attemptNumber == other.attemptNumber
            && modelFingerprint.equals(other.modelFingerprint)
            && promptVersion.equals(other.promptVersion)
            && rubricVersion.equals(other.rubricVersion)
            && outputSchemaVersion.equals(other.outputSchemaVersion)
            && inputFingerprint.equals(other.inputFingerprint);
    }

    private PushSemanticStageAttempt copy(
        AttemptStatus nextStatus,
        String nextOutputFingerprint,
        FailureReason nextFailure,
        int nextInputTokens,
        int nextOutputTokens,
        long nextLatencyMillis,
        Instant nextStartedAt,
        Instant nextCompletedAt
    ) {
        return new PushSemanticStageAttempt(
            attemptId,
            semanticBatchId,
            semanticExecutionId,
            rowEvaluationId,
            taskType,
            candidateRef,
            evaluatorVersionId,
            attemptNumber,
            nextStatus,
            modelFingerprint,
            promptVersion,
            rubricVersion,
            outputSchemaVersion,
            inputFingerprint,
            nextOutputFingerprint,
            nextFailure,
            nextInputTokens,
            nextOutputTokens,
            nextLatencyMillis,
            nextStartedAt,
            nextCompletedAt
        );
    }

    private static IllegalStateException transitionRejected() {
        return new IllegalStateException(
            "semantic attempt transition is not allowed"
        );
    }

    private static void reference(String value, String field) {
        if (!value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void version(String value, String field) {
        if (value == null
            || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be lowercase SHA-256"
            );
        }
    }

    public enum AttemptStatus {
        QUEUED(false),
        RUNNING(false),
        COMPLETED(true),
        ABSTAINED(true),
        INVALID_OUTPUT(true),
        REJECTED_BY_VALIDATOR(true),
        RETRYABLE_FAILURE(true),
        FAILED(true);

        private final boolean terminal;

        AttemptStatus(boolean terminal) {
            this.terminal = terminal;
        }

        public boolean terminal() {
            return terminal;
        }
    }

    public enum FailureReason {
        MODEL_ABSTAINED,
        TRANSPORT_UNAVAILABLE,
        TIMEOUT,
        OUT_OF_MEMORY,
        CONTEXT_OVERFLOW,
        TRUNCATED_OUTPUT,
        SCHEMA_OUTPUT_INVALID,
        MISSING_RESULT,
        SECURITY_VIOLATION,
        REFERENCE_OWNERSHIP_VIOLATION,
        INVENTED_EVIDENCE_OR_LITERAL,
        CROSS_TASK_SCHEMA,
        BUDGET_EXHAUSTED,
        WALL_TIME_EXHAUSTED,
        CIRCUIT_OPEN,
        CAPABILITY_MISMATCH,
        RETRY_DEFERRED,
        CANCELLED,
        UNKNOWN_RUNTIME_FAILURE
    }
}
