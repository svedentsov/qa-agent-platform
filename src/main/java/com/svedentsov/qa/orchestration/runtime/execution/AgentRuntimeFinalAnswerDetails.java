package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали наблюдения для финального ответа, который вернул планировщик агентской среды.
 */
public final record AgentRuntimeFinalAnswerDetails(String source) {

    public AgentRuntimeFinalAnswerDetails {
        source = AgentRuntimeRedactor.redactText(source);
    }

    public static AgentRuntimeFinalAnswerDetails planner() {
        return new AgentRuntimeFinalAnswerDetails("planner");
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("source", source == null || source.isBlank() ? "planner" : source);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
