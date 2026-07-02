package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Читает trace из data-поля результата планового runtime-запуска.
 */
final class ScheduledAgentRuntimeTraceDataReader {

    private static final String TRACE = "trace";

    private ScheduledAgentRuntimeTraceDataReader() {
    }

    static List<Map<String, Object>> traceFromData(Object data) {
        if (!(data instanceof Map<?, ?> map) || !(map.get(TRACE) instanceof List<?> trace)) {
            return List.of();
        }
        List<Map<String, Object>> normalizedTrace = new ArrayList<>();
        trace.forEach(event -> {
            if (event instanceof Map<?, ?> eventMap) {
                normalizedTrace.add(AgentRuntimeImmutableMaps.copyNestedStringKeys(eventMap));
            }
        });
        return List.copyOf(normalizedTrace);
    }
}
