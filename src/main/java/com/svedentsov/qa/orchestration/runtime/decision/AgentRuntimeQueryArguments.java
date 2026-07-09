package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированные аргументы действий агентской среды, которым нужен исходный пользовательский запрос.
 */
public record AgentRuntimeQueryArguments(String query) {

    public AgentRuntimeQueryArguments {
        query = Objects.requireNonNull(query, "Нужно передать текст запроса");
    }

    public static AgentRuntimeQueryArguments fromQuery(String query) {
        return new AgentRuntimeQueryArguments(query);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
