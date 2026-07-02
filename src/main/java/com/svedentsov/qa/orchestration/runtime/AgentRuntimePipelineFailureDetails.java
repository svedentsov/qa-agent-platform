package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные details для контролируемых отказов `CALL_PIPELINE`.
 */
record AgentRuntimePipelineFailureDetails(String decisionType, String target, String errorType) {

    AgentRuntimePipelineFailureDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        errorType = redactNullableText(errorType);
    }

    static AgentRuntimePipelineFailureDetails missingTarget() {
        return new AgentRuntimePipelineFailureDetails("CALL_PIPELINE", null, null);
    }

    static AgentRuntimePipelineFailureDetails unavailableTarget(String target) {
        return new AgentRuntimePipelineFailureDetails(null, target, null);
    }

    static AgentRuntimePipelineFailureDetails executionError(Throwable error) {
        return new AgentRuntimePipelineFailureDetails(
                null,
                null,
                error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "target", target);
        putIfPresent(details, "errorType", errorType);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
