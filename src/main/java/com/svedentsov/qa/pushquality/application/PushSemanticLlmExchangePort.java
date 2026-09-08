package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Persists the exact visible request messages and final LLM answer.
 */
public interface PushSemanticLlmExchangePort {

    Mono<Void> record(Exchange exchange);

    Mono<Void> recordCacheReuse(CacheReuse reuse);

    record CacheReuse(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId,
        UUID sourceExecutionId, UUID sourceAttemptId, String evaluationFingerprint) {
        public CacheReuse {
            Objects.requireNonNull(projectId);
            Objects.requireNonNull(runId);
            Objects.requireNonNull(semanticBatchId);
            Objects.requireNonNull(attemptId);
            Objects.requireNonNull(sourceExecutionId);
            Objects.requireNonNull(sourceAttemptId);
            if (attemptId.equals(sourceAttemptId) || evaluationFingerprint == null
                || !evaluationFingerprint.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid cache reuse lineage");
            }
        }
    }

    /**
     * Reads one exact append-only exchange within its full project scope.
     */
    Mono<Exchange> find(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        UUID attemptId
    );

    static String visibleRequest(SecuredRequest request) {
        SecuredRequest required = Objects.requireNonNull(request, "request");
        return "[system]\n"
            + required.promptEnvelope().systemMessage()
            + "\n\n[user]\n"
            + required.promptEnvelope().userMessage();
    }

    record Exchange(
        UUID attemptId,
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        String taskType,
        String providerName,
        String modelName,
        String promptVersion,
        String requestText,
        String responseText,
        String unavailableReason,
        boolean tokenUsageConfirmed,
        Integer inputTokens,
        Integer outputTokens,
        Long inputProcessingNanos,
        Long outputProcessingNanos,
        Long providerTotalDurationNanos,
        Long providerLoadDurationNanos,
        PushSemanticResolvedInferenceManifest.Manifest inferenceManifest,
        PushSemanticTransportSnapshot transportSnapshot,
        PushSemanticRuntimeContractReceipt runtimeReceipt,
        PushSemanticGuardedResponseReceipt guardedResponseReceipt
    ) {
        public Exchange {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            taskType = required(taskType, "taskType", 80);
            if (providerName != null) {
                providerName = required(
                    providerName,
                    "providerName",
                    120
                );
            }
            modelName = required(modelName, "modelName", 160);
            promptVersion = required(promptVersion, "promptVersion", 160);
            if (inferenceManifest != null
                && (!inferenceManifest.taskType().name().equals(taskType)
                    || !inferenceManifest.modelName().equals(modelName))) {
                throw new IllegalArgumentException("inference snapshot binding is invalid");
            }
            requestText = required(requestText, "requestText", 1_048_576);
            if ((responseText == null) == (unavailableReason == null)) {
                throw new IllegalArgumentException(
                    "Exactly one response value or unavailable reason is required"
                );
            }
            if (responseText != null) {
                responseText = required(
                    responseText,
                    "responseText",
                    1_048_576
                );
            }
            if (unavailableReason != null
                && !unavailableReason.matches("[A-Z][A-Z0-9_]{0,79}")) {
                throw new IllegalArgumentException(
                    "unavailableReason is invalid"
                );
            }
            if (guardedResponseReceipt != null
                && (!guardedResponseReceipt.taskType().name().equals(taskType)
                    || !guardedResponseReceipt.matchesOutput(responseText))) {
                throw new IllegalArgumentException("guarded response receipt binding is invalid");
            }
            if (guardedResponseReceipt != null
                && (tokenUsageConfirmed && (!Objects.equals(inputTokens, guardedResponseReceipt.inputTokens())
                    || !Objects.equals(outputTokens, guardedResponseReceipt.outputTokens()))
                    || providerTotalDurationNanos != null
                    && !providerTotalDurationNanos.equals(guardedResponseReceipt.totalDurationNanos()))) {
                throw new IllegalArgumentException("guarded response receipt telemetry binding is invalid");
            }
            if (tokenUsageConfirmed
                != (inputTokens != null && outputTokens != null)
                || inputTokens != null
                && (inputTokens < 0 || outputTokens < 0)) {
                throw new IllegalArgumentException(
                    "token usage telemetry is invalid"
                );
            }
            if ((inputProcessingNanos == null)
                != (outputProcessingNanos == null)
                || inputProcessingNanos != null
                && (inputProcessingNanos <= 0
                    || outputProcessingNanos <= 0)) {
                throw new IllegalArgumentException(
                    "directional processing telemetry is invalid"
                );
            }
            if ((providerTotalDurationNanos == null)
                != (providerLoadDurationNanos == null)
                || providerTotalDurationNanos != null
                && (inputProcessingNanos == null
                    || providerTotalDurationNanos <= 0
                    || providerLoadDurationNanos < 0
                    || providerTotalDurationNanos
                    < providerLoadDurationNanos
                    + inputProcessingNanos
                    + outputProcessingNanos)) {
                throw new IllegalArgumentException(
                    "provider lifecycle telemetry is invalid"
                );
            }
        }

        private static String required(
            String value,
            String field,
            int maximum
        ) {
            Objects.requireNonNull(value, field);
            if (value.isBlank() || value.length() > maximum) {
                throw new IllegalArgumentException(field + " is invalid");
            }
            return value;
        }
    }
}
