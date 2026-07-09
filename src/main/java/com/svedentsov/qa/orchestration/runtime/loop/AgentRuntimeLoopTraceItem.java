package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Одна запись трассы основного агентского цикла.
 *
 * <p>Record централизует порядок ключей и обязательное редактирование сообщения/деталей перед тем,
 * как событие попадет в траекторию, повтор и UI.</p>
 */
record AgentRuntimeLoopTraceItem(
    String event,
    String message,
    String timestamp,
    Map<String, Object> details
) {

    AgentRuntimeLoopTraceItem {
        event = event == null ? "" : event;
        message = AgentRuntimeRedactor.redactText(message);
        timestamp = timestamp == null ? "" : timestamp;
        details = AgentRuntimeRedactor.redactMap(details);
    }

    static AgentRuntimeLoopTraceItem from(String event, String message, Map<String, Object> details, Instant timestamp) {
        return new AgentRuntimeLoopTraceItem(
            event,
            message,
            timestamp == null ? "" : timestamp.toString(),
            details
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("event", event);
        item.put("message", message);
        item.put("timestamp", timestamp);
        item.put("details", details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(item);
    }
}
