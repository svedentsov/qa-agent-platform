package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Событие трассы для возврата результата фоновой дочерней задачи в историю агентской среды.
 *
 * <p>Событие сохраняет прежнюю форму без метки времени, потому что фоновый повторный вход дописывает
 * уже готовую дочернюю траекторию и отдельную запись возврата результата.</p>
 */
record AgentBackgroundChildResultReentryTraceEvent(
        String event,
        String message,
        Map<String, Object> details
) {

    AgentBackgroundChildResultReentryTraceEvent {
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
