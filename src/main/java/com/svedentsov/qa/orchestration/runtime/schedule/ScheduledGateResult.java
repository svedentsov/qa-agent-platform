package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Хранит компактный набор данных Scheduled Gate Result, передаваемый внутри контура планировщика agent runtime.
 */
record ScheduledGateResult(
        boolean wakeAgent,
        String reason,
        Map<String, Object> context,
        Map<String, Object> raw
) {

    ScheduledGateResult {
        reason = AgentRuntimeRedactor.redactText(reason);
        context = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(context));
        raw = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(raw));
    }

    Map<String, Object> metadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("scheduledGateWakeAgent", wakeAgent);
        if (reason != null && !reason.isBlank()) {
            metadata.put("scheduledGateReason", reason);
        }
        if (!context.isEmpty()) {
            metadata.put("scheduledGateContext", context);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }
}
