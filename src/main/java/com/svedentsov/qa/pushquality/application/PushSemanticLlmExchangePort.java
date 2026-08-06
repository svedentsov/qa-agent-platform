package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Persists the exact visible request messages and final LLM answer. */
public interface PushSemanticLlmExchangePort {

    Mono<Void> record(Exchange exchange);

    /** Reads one exact append-only exchange within its full project scope. */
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
            String modelName,
            String promptVersion,
            String requestText,
            String responseText,
            String unavailableReason
    ) {
        public Exchange {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            taskType = required(taskType, "taskType", 80);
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
