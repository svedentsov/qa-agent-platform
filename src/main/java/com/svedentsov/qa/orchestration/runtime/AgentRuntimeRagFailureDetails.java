package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали контролируемых отказов `CALL_RAG`.
 */
record AgentRuntimeRagFailureDetails(
    String decisionType,
    String errorType,
    String failureCode,
    Boolean retryable
) {

    AgentRuntimeRagFailureDetails {
        decisionType = redactNullable(decisionType);
        errorType = redactNullable(errorType);
        failureCode = redactNullable(failureCode);
    }

    static AgentRuntimeRagFailureDetails missingQuery() {
        return new AgentRuntimeRagFailureDetails("CALL_RAG", null, null, null);
    }

    static AgentRuntimeRagFailureDetails executionError(Throwable error) {
        if (error instanceof SourceResolutionException sourceError) {
            return new AgentRuntimeRagFailureDetails(
                "CALL_RAG",
                error.getClass().getSimpleName(),
                sourceError.publicFailure().code().name(),
                sourceError.retryable()
            );
        }
        return new AgentRuntimeRagFailureDetails(
            null,
            error == null ? null : error.getClass().getSimpleName(),
            null,
            null
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "errorType", errorType);
        putIfPresent(details, "failureCode", failureCode);
        if (retryable != null) {
            details.put("retryable", retryable);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, String value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullable(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
