package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные аргументы для детерминированных решений `CALL_AGENT`.
 */
public record AgentRuntimeCallAgentArguments(
        String query,
        String subtask,
        boolean delegatedRuntime,
        boolean explicitAgentMention
) {

    public static AgentRuntimeCallAgentArguments slashMention(String query) {
        return new AgentRuntimeCallAgentArguments(query, null, false, true);
    }

    public static AgentRuntimeCallAgentArguments delegatedMention(String query, String subtask) {
        return new AgentRuntimeCallAgentArguments(query == null ? "" : query, subtask, true, true);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        if (hasText(subtask)) {
            arguments.put("subtask", subtask);
        }
        if (delegatedRuntime) {
            arguments.put("delegatedRuntime", true);
        }
        if (explicitAgentMention) {
            arguments.put("explicitAgentMention", true);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
