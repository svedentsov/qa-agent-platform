package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Locale;

public interface AgentRuntimeProviderDecisionAdapter {
    AgentRuntimePlannerDecisionDto adapt(JsonNode response);
    boolean supports(JsonNode response);

    static boolean containsSerializedToolCall(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("tool_calls")
                || normalized.contains("function_call")
                || normalized.contains("\"function\"") && normalized.contains("\"arguments\"");
    }
}
