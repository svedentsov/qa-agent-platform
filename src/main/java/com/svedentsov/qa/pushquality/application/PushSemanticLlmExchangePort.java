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

    /**
     * Reads one exact append-only exchange within its full project scope.
     */
    default Mono<Exchange> find(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        UUID attemptId
    ) {
        return Mono.empty();
    }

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
        Long providerLoadDurationNanos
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

        public Exchange(
            UUID attemptId,
            UUID projectId,
            UUID runId,
            UUID semanticBatchId,
            String taskType,
            String modelName,
            String promptVersion,
            String requestText,
            String responseText,
            String unavailableReason
        ) {
            this(
                attemptId,
                projectId,
                runId,
                semanticBatchId,
                taskType,
                null,
                modelName,
                promptVersion,
                requestText,
                responseText,
                unavailableReason,
                false,
                null,
                null,
                null,
                null,
                null,
                null
            );
        }

        public Exchange(
            UUID attemptId,
            UUID projectId,
            UUID runId,
            UUID semanticBatchId,
            String taskType,
            String modelName,
            String promptVersion,
            String requestText,
            String responseText,
            String unavailableReason,
            Long inputProcessingNanos,
            Long outputProcessingNanos
        ) {
            this(
                attemptId,
                projectId,
                runId,
                semanticBatchId,
                taskType,
                null,
                modelName,
                promptVersion,
                requestText,
                responseText,
                unavailableReason,
                false,
                null,
                null,
                inputProcessingNanos,
                outputProcessingNanos,
                null,
                null
            );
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

    static PushSemanticLlmExchangePort noOp() {
        return exchange -> Mono.empty();
    }
}
