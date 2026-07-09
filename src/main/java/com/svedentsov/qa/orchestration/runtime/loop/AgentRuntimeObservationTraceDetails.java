package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали события трассы с наблюдением после выполнения одного действия агентской среды.
 *
 * <p>В трассу попадает уже отредактированный {@link AgentRuntimeObservation}: сообщение для планировщика/инструмента
 * формате и безопасные details без сырых секретов.</p>
 */
record AgentRuntimeObservationTraceDetails(
        String capabilityName,
        String status,
        String summary,
        Map<String, Object> message,
        Map<String, Object> details
) {

    AgentRuntimeObservationTraceDetails {
        capabilityName = AgentRuntimeRedactor.redactText(capabilityName);
        status = AgentRuntimeRedactor.redactText(status);
        summary = AgentRuntimeRedactor.redactText(summary);
        message = safeMessage(message);
        details = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(details)
        );
    }

    static AgentRuntimeObservationTraceDetails from(AgentRuntimeObservation observation) {
        return new AgentRuntimeObservationTraceDetails(
                observation.capabilityName(),
                observation.status().name(),
                observation.summary(),
                observation.messageLike(),
                observation.details()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> traceDetails = new LinkedHashMap<>();
        traceDetails.put("capabilityName", capabilityName);
        traceDetails.put("status", status);
        traceDetails.put("summary", summary);
        traceDetails.put("message", message);
        traceDetails.put("details", details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(traceDetails);
    }

    private static Map<String, Object> safeMessage(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key == null) {
                return;
            }
            if (value == null) {
                result.put(key, null);
                return;
            }
            result.put(key, "content".equals(key)
                    ? AgentRuntimeRedactor.redactValue(value)
                    : AgentRuntimeRedactor.redactValue(key, value));
        });
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }
}
