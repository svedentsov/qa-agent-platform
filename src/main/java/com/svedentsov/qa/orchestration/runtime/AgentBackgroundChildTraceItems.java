package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Читает уже записанную дочернюю траекторию из деталей наблюдения фоновой делегации.
 */
final class AgentBackgroundChildTraceItems {

    private static final String CHILD_TRACE = "childTrace";
    private static final String EVENT = "event";

    private AgentBackgroundChildTraceItems() {
    }

    static List<Map<String, Object>> fromObservation(AgentRuntimeObservation observation) {
        if (observation == null || !(observation.details().get(CHILD_TRACE) instanceof List<?> rawTrace)) {
            return List.of();
        }
        List<Map<String, Object>> trace = new ArrayList<>();
        for (Object item : rawTrace) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> event = AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
                if (hasEventName(event)) {
                    trace.add(event);
                }
            }
        }
        return List.copyOf(trace);
    }

    private static boolean hasEventName(Map<String, Object> event) {
        Object value = event.get(EVENT);
        String name = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return name != null && !name.isBlank();
    }
}
