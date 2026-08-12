package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.util.Objects;
import java.util.UUID;

/**
 * Durable outcome of one configurable evaluator stage invocation.
 */
public record PushSemanticStageReceipt(
    UUID semanticExecutionId,
    UUID semanticBatchId,
    SemanticTaskType taskType,
    @JsonIgnore PushSemanticBatchAccess access,
    Status status,
    UUID stageResultId,
    String outputFingerprint,
    String securedRequestDigest,
    String sourceSecuredRequestDigest,
    String providerOutputDigest,
    int resultCount,
    boolean replay,
    boolean providerReasoningDiscarded,
    int inputTokens,
    int outputTokens,
    CacheStatus cacheStatus,
    String evaluationFingerprint,
    UUID cacheSourceExecutionId,
    UUID cacheSourceStageAttemptId,
    String failureCode,
    boolean retryable
) {

    private static final String HASH_PATTERN = "[0-9a-f]{64}";
    private static final String MACHINE_CODE_PATTERN =
        "[A-Z][A-Z0-9_]{0,79}";

    public PushSemanticStageReceipt {
        Objects.requireNonNull(semanticExecutionId, "semanticExecutionId");
        Objects.requireNonNull(semanticBatchId, "semanticBatchId");
        Objects.requireNonNull(taskType, "taskType");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(status, "status");
        if (inputTokens < 0 || outputTokens < 0) {
            throw new IllegalArgumentException(
                "semantic receipt token usage is invalid"
            );
        }
        if (!semanticBatchId.equals(access.semanticBatchId())
            || taskType != access.taskType()) {
            throw new IllegalArgumentException(
                "semantic receipt access binding is invalid"
            );
        }
        if (status == Status.STORED) {
            Objects.requireNonNull(stageResultId, "stageResultId");
            requireHash(outputFingerprint, "outputFingerprint");
            requireHash(securedRequestDigest, "securedRequestDigest");
            requireHash(
                sourceSecuredRequestDigest,
                "sourceSecuredRequestDigest"
            );
            requireHash(providerOutputDigest, "providerOutputDigest");
            requireHash(evaluationFingerprint, "evaluationFingerprint");
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            boolean reused = cacheStatus == CacheStatus.REUSED;
            if (resultCount != 1
                || reused && (inputTokens != 0 || outputTokens != 0)
                || reused != (cacheSourceExecutionId != null)
                || reused != (cacheSourceStageAttemptId != null)
                || failureCode != null
                || retryable) {
                throw new IllegalArgumentException(
                    "stored semantic receipt is invalid"
                );
            }
        } else if (status == Status.REPLAYED) {
            Objects.requireNonNull(stageResultId, "stageResultId");
            requireHash(outputFingerprint, "outputFingerprint");
            if (resultCount != 1
                || !replay
                || securedRequestDigest != null
                || sourceSecuredRequestDigest != null
                || providerOutputDigest != null
                || providerReasoningDiscarded
                || inputTokens != 0
                || outputTokens != 0
                || cacheStatus != null
                || evaluationFingerprint != null
                || cacheSourceExecutionId != null
                || cacheSourceStageAttemptId != null
                || failureCode != null
                || retryable) {
                throw new IllegalArgumentException(
                    "replayed semantic receipt is invalid"
                );
            }
        } else if (stageResultId != null
            || outputFingerprint != null
            || securedRequestDigest != null
            || sourceSecuredRequestDigest != null
            || providerOutputDigest != null
            || cacheStatus != null
            || evaluationFingerprint != null
            || cacheSourceExecutionId != null
            || cacheSourceStageAttemptId != null
            || resultCount != 0
            || replay
            || providerReasoningDiscarded
            || failureCode == null
            || !failureCode.matches(MACHINE_CODE_PATTERN)) {
            throw new IllegalArgumentException(
                "failed semantic receipt is invalid"
            );
        }
    }

    static PushSemanticStageReceipt stored(
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticBatchAccess access,
        UUID stageResultId,
        String outputFingerprint,
        String securedRequestDigest,
        String sourceSecuredRequestDigest,
        String providerOutputDigest,
        boolean replay,
        boolean providerReasoningDiscarded,
        int inputTokens,
        int outputTokens,
        CacheStatus cacheStatus,
        String evaluationFingerprint,
        UUID cacheSourceExecutionId,
        UUID cacheSourceStageAttemptId
    ) {
        return new PushSemanticStageReceipt(
            call.plannedCallId(),
            access.semanticBatchId(),
            call.taskType(),
            access,
            Status.STORED,
            stageResultId,
            outputFingerprint,
            securedRequestDigest,
            sourceSecuredRequestDigest,
            providerOutputDigest,
            1,
            replay,
            providerReasoningDiscarded,
            inputTokens,
            outputTokens,
            cacheStatus,
            evaluationFingerprint,
            cacheSourceExecutionId,
            cacheSourceStageAttemptId,
            null,
            false
        );
    }

    static PushSemanticStageReceipt replayed(
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticBatchAccess access,
        UUID stageResultId,
        String outputFingerprint
    ) {
        return new PushSemanticStageReceipt(
            call.plannedCallId(),
            access.semanticBatchId(),
            call.taskType(),
            access,
            Status.REPLAYED,
            stageResultId,
            outputFingerprint,
            null,
            null,
            null,
            1,
            true,
            false,
            0,
            0,
            null,
            null,
            null,
            null,
            null,
            false
        );
    }

    static PushSemanticStageReceipt failed(
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticBatchAccess access,
        String failureCode,
        boolean retryable
    ) {
        return failed(call, access, failureCode, retryable, 0, 0);
    }

    static PushSemanticStageReceipt failed(
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticBatchAccess access,
        String failureCode,
        boolean retryable,
        int inputTokens,
        int outputTokens
    ) {
        return new PushSemanticStageReceipt(
            call.plannedCallId(),
            access.semanticBatchId(),
            call.taskType(),
            access,
            Status.FAILED,
            null,
            null,
            null,
            null,
            null,
            0,
            false,
            false,
            inputTokens,
            outputTokens,
            null,
            null,
            null,
            null,
            failureCode,
            retryable
        );
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches(HASH_PATTERN)) {
            throw new IllegalArgumentException(
                field + " must be a lowercase SHA-256 hash"
            );
        }
    }

    public enum Status {
        STORED,
        REPLAYED,
        FAILED
    }
}
