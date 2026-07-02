package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированный trace event для планового запуска агентского runtime.
 */
record ScheduledAgentRuntimeTraceEventPayload(
        String event,
        String message,
        Map<String, Object> details
) {

    ScheduledAgentRuntimeTraceEventPayload {
        event = event == null ? "" : event;
        message = AgentRuntimeRedactor.redactText(message);
        details = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(details));
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", event);
        payload.put("message", message);
        payload.put("details", details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }
}
