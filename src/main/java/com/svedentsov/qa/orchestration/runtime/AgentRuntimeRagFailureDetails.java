package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали контролируемых отказов `CALL_RAG`.
 */
record AgentRuntimeRagFailureDetails(String decisionType, String errorType) {

    AgentRuntimeRagFailureDetails {
        decisionType = redactNullable(decisionType);
        errorType = redactNullable(errorType);
    }

    static AgentRuntimeRagFailureDetails missingQuery() {
        return new AgentRuntimeRagFailureDetails("CALL_RAG", null);
    }

    static AgentRuntimeRagFailureDetails executionError(Throwable error) {
        return new AgentRuntimeRagFailureDetails(
                null,
                error == null ? null : error.getClass().getSimpleName()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "errorType", errorType);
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
