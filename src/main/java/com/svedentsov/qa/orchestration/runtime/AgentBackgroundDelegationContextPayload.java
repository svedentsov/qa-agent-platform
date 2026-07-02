package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Обертка полезной нагрузки для передачи долговременного дескриптора фоновой делегации в дочернюю агентскую среду.
 *
 * <p>Старый внешний JSON-подобный контракт сохраняется: дочерний контекст получает ID дескриптора,
 * текущий статус, признак фонового запуска и политику поздней доставки результата.</p>
 */
final record AgentBackgroundDelegationContextPayload(
        Map<String, Object> basePayload,
        UUID asyncDelegationHandleId,
        AgentAsyncDelegationRegistry.Status asyncDelegationStatus
) {

    AgentBackgroundDelegationContextPayload {
        basePayload = AgentRuntimeImmutableMaps.copyNestedNullableValues(basePayload);
    }

    static AgentContext attachTo(
            AgentContext context,
            AgentAsyncDelegationRegistry.Entry entry
    ) {
        if (context == null || entry == null) {
            return context;
        }
        Map<String, Object> payload = new AgentBackgroundDelegationContextPayload(
                context.payload(),
                entry.handleId(),
                entry.status()
        ).toMap();
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>(basePayload);
        payload.put("asyncDelegationHandleId", id(asyncDelegationHandleId));
        payload.put("asyncDelegationStatus", status(asyncDelegationStatus));
        payload.put("background", true);
        payload.put("notificationPolicy", "append_late_result_to_parent_chat");
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private static String status(AgentAsyncDelegationRegistry.Status value) {
        return value == null ? "" : value.name();
    }
}
