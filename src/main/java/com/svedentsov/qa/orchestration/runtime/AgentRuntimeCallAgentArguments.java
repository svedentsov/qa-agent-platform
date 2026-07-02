package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные аргументы для детерминированных решений `CALL_AGENT`.
 */
record AgentRuntimeCallAgentArguments(
        String query,
        String subtask,
        boolean delegatedRuntime,
        boolean explicitAgentMention
) {

    static AgentRuntimeCallAgentArguments slashMention(String query) {
        return new AgentRuntimeCallAgentArguments(query, null, false, true);
    }

    static AgentRuntimeCallAgentArguments delegatedMention(String query, String subtask) {
        return new AgentRuntimeCallAgentArguments(query == null ? "" : query, subtask, true, true);
    }

    Map<String, Object> toMap() {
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
