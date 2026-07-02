package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Arguments для явной пользовательской команды `SESSION_SEARCH`.
 */
record AgentRuntimeExplicitSessionSearchArguments(
        String query,
        Integer limit
) {

    Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        if (limit != null) {
            arguments.put("limit", limit);
        }
        arguments.put("explicitSessionSearch", true);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
