package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированные аргументы действий агентской среды, которым нужен исходный пользовательский запрос.
 */
record AgentRuntimeQueryArguments(String query) {

    AgentRuntimeQueryArguments {
        query = Objects.requireNonNull(query, "Нужно передать текст запроса");
    }

    static AgentRuntimeQueryArguments fromQuery(String query) {
        return new AgentRuntimeQueryArguments(query);
    }

    Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
