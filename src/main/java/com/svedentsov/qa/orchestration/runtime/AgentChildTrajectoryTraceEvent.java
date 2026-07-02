package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Одно событие синтетической траектории дочерней агентской среды.
 *
 * <p>Событие намеренно сохраняет прежний контракт без timestamp: эта форма уже используется
 * кодом траектории и повтора для дочерних делегированных прогонов.</p>
 */
record AgentChildTrajectoryTraceEvent(
        String event,
        String message,
        Map<String, Object> details
) {

    AgentChildTrajectoryTraceEvent {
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
