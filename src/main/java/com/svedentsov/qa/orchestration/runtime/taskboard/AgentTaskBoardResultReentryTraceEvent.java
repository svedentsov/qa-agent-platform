package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Trace-событие возврата результата доски задач в runtime-историю.
 *
 * <p>Контракт намеренно остается без timestamp, как и прежняя task-board re-entry запись.</p>
 */
record AgentTaskBoardResultReentryTraceEvent(
        String event,
        String message,
        Map<String, Object> details
) {

    AgentTaskBoardResultReentryTraceEvent {
        event = event == null ? "" : event;
        message = AgentRuntimeRedactor.redactText(message);
        details = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNullableValues(details));
    }

    Map<String, Object> toMap() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("event", event);
        item.put("message", message);
        item.put("details", details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(item);
    }
}
