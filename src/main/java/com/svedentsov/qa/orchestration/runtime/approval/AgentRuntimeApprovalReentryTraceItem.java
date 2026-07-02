package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Верхнеуровневая запись трассы для возврата результата подтверждения или отклонения в чат.
 *
 * <p>Контракт остается без отметки времени и сохраняет прежний порядок ключей `event/message/details`.</p>
 */
record AgentRuntimeApprovalReentryTraceItem(
        String event,
        String message,
        Map<String, Object> details
) {

    AgentRuntimeApprovalReentryTraceItem {
        event = event == null ? "" : event;
        message = AgentRuntimeRedactor.redactText(message);
        details = AgentRuntimeRedactor.redactMap(details);
    }

    Map<String, Object> toMap() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("event", event);
        item.put("message", message);
        item.put("details", details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(item);
    }
}
