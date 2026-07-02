package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали наблюдения для финального ответа, который вернул планировщик агентской среды.
 */
final record AgentRuntimeFinalAnswerDetails(String source) {

    AgentRuntimeFinalAnswerDetails {
        source = AgentRuntimeRedactor.redactText(source);
    }

    static AgentRuntimeFinalAnswerDetails planner() {
        return new AgentRuntimeFinalAnswerDetails("planner");
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("source", source == null || source.isBlank() ? "planner" : source);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
