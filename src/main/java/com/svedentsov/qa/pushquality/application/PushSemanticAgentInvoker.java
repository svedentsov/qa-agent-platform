package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Application-owned semantic runtime port. Agent-runtime maps and security
 * context types are decoded by the secured adapter and never cross this port.
 */
public interface PushSemanticAgentInvoker {

    Mono<Result> invoke(Command command);

    record Command(
        UUID approvalId,
        UUID semanticExecutionId,
        PushSemanticBatchAccess batchAccess,
        SemanticCachePolicy semanticCachePolicy,
        int attemptNumber
    ) {

        public Command {
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(
                semanticExecutionId,
                "semanticExecutionId"
            );
            Objects.requireNonNull(batchAccess, "batchAccess");
            Objects.requireNonNull(
                semanticCachePolicy,
                "semanticCachePolicy"
            );
            if (attemptNumber < 1
                || attemptNumber > PushSemanticRetryPolicy.MAX_ATTEMPTS) {
                throw new IllegalArgumentException(
                    "attemptNumber is outside the semantic retry policy"
                );
            }
        }

        public Command(
            UUID approvalId,
            UUID semanticExecutionId,
            PushSemanticBatchAccess batchAccess,
            SemanticCachePolicy semanticCachePolicy
        ) {
            this(
                approvalId,
                semanticExecutionId,
                batchAccess,
                semanticCachePolicy,
                1
            );
        }

        public Command(
            UUID approvalId,
            UUID semanticExecutionId,
            PushSemanticBatchAccess batchAccess
        ) {
            this(
                approvalId,
                semanticExecutionId,
                batchAccess,
                SemanticCachePolicy.ALLOW_REUSE,
                1
            );
        }
    }

    record Result(
        Status status,
        SuccessDetails success,
        FailureDetails failure
    ) {

        public Result {
            Objects.requireNonNull(status, "status");
            boolean successful = status == Status.SUCCESS;
            boolean failed = status == Status.FAILURE;
            if (successful != (success != null)
                || failed != (failure != null)) {
                throw new IllegalArgumentException(
                    "semantic agent result variants are inconsistent"
                );
            }
        }

        public static Result succeeded(SuccessDetails details) {
            return new Result(
                Status.SUCCESS,
                Objects.requireNonNull(details, "details"),
                null
            );
        }

        public static Result failed(FailureDetails details) {
            return new Result(
                Status.FAILURE,
                null,
                Objects.requireNonNull(details, "details")
            );
        }

        public static Result pending() {
            return new Result(Status.PENDING, null, null);
        }
    }

    record SuccessDetails(
        UUID semanticExecutionId,
        UUID semanticBatchId,
        SemanticTaskType taskType,
        UUID stageResultId,
        String outputFingerprint,
        int resultCount,
        boolean replay,
        String securedRequestDigest,
        String sourceSecuredRequestDigest,
        String providerOutputDigest,
        boolean providerReasoningDiscarded,
        TokenUsage usage,
        CacheStatus cacheStatus,
        String evaluationFingerprint,
        UUID cacheSourceExecutionId,
        UUID cacheSourceStageAttemptId
    ) {

        public SuccessDetails {
            Objects.requireNonNull(
                semanticExecutionId,
                "semanticExecutionId"
            );
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(stageResultId, "stageResultId");
            hash(outputFingerprint, "outputFingerprint");
            hash(securedRequestDigest, "securedRequestDigest");
            hash(
                sourceSecuredRequestDigest,
                "sourceSecuredRequestDigest"
            );
            hash(providerOutputDigest, "providerOutputDigest");
            hash(evaluationFingerprint, "evaluationFingerprint");
            Objects.requireNonNull(usage, "usage");
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            if (resultCount < 0
                || (cacheSourceExecutionId == null)
                != (cacheSourceStageAttemptId == null)
                || (cacheStatus == CacheStatus.REUSED)
                != (cacheSourceExecutionId != null)) {
                throw new IllegalArgumentException(
                    "semantic agent success details are invalid"
                );
            }
        }
    }

    record FailureDetails(
        String failureCode,
        boolean retryable,
        TokenUsage usage
    ) {

        public FailureDetails {
            if (failureCode == null
                || !failureCode.matches("[A-Z][A-Z0-9_]{0,79}")) {
                throw new IllegalArgumentException(
                    "semantic agent failure code is invalid"
                );
            }
            Objects.requireNonNull(usage, "usage");
        }
    }

    record TokenUsage(
        int inputTokens,
        int outputTokens,
        boolean confirmed
    ) {

        public TokenUsage {
            if (inputTokens < 0
                || outputTokens < 0
                || !confirmed
                && (inputTokens != 0 || outputTokens != 0)) {
                throw new IllegalArgumentException(
                    "semantic agent usage is invalid"
                );
            }
        }

        public static TokenUsage confirmed(
            int inputTokens,
            int outputTokens
        ) {
            return new TokenUsage(inputTokens, outputTokens, true);
        }

        public static TokenUsage unavailable() {
            return new TokenUsage(0, 0, false);
        }
    }

    enum Status {
        SUCCESS,
        FAILURE,
        PENDING
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be lowercase SHA-256"
            );
        }
    }
}
