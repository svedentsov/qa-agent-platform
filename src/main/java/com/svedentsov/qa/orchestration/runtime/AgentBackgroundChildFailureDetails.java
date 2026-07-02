package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали ошибки фоновой дочерней агентской среды, привязанные к долговременному дескриптору.
 */
final record AgentBackgroundChildFailureDetails(
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        UUID asyncDelegationHandleId,
        Throwable error
) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("asyncDelegationHandleId", id(asyncDelegationHandleId));
        details.put("errorType", error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
