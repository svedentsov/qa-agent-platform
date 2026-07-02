package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали отказов и исключений при выполнении {@code CALL_AGENT}.
 */
final record AgentRuntimeAgentCallFailureDetails(
        String decisionType,
        String target,
        String errorType,
        String customAgentId
) {

    AgentRuntimeAgentCallFailureDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        errorType = redactNullableText(errorType);
        customAgentId = redactNullableText(customAgentId);
    }

    static AgentRuntimeAgentCallFailureDetails missingTarget() {
        return new AgentRuntimeAgentCallFailureDetails("CALL_AGENT", null, null, null);
    }

    static AgentRuntimeAgentCallFailureDetails targetUnavailable(String target) {
        return new AgentRuntimeAgentCallFailureDetails(null, target, null, null);
    }

    static AgentRuntimeAgentCallFailureDetails executionError(Throwable error) {
        return new AgentRuntimeAgentCallFailureDetails(null, null, errorType(error), null);
    }

    static AgentRuntimeAgentCallFailureDetails customAgentExecutionError(Throwable error, String customAgentId) {
        return new AgentRuntimeAgentCallFailureDetails(null, null, errorType(error), nullToEmpty(customAgentId));
    }

    static AgentRuntimeAgentCallFailureDetails empty() {
        return new AgentRuntimeAgentCallFailureDetails(null, null, null, null);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "target", target);
        putIfPresent(details, "errorType", errorType);
        putIfPresent(details, "customAgentId", customAgentId);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String errorType(Throwable error) {
        return error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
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
