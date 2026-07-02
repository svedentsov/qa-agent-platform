package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные данные отказа планового запуска агентского режима.
 */
record ScheduledAgentRuntimeFailureData(String error) {

    static final String ERROR_KEY = "error";

    static ScheduledAgentRuntimeFailureData fromMessage(String message) {
        return new ScheduledAgentRuntimeFailureData(message);
    }

    Map<String, Object> toMap() {
        Map<String, Object> data = new LinkedHashMap<>();
        if (error != null) {
            data.put(ERROR_KEY, AgentRuntimeRedactor.redactText(error));
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(data);
    }
}
