package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали отказа делегирования, когда новая дочерняя агентская среда недоступна.
 */
final record AgentChildRuntimeUnavailableDetails(
        String target,
        String parentExecutionId,
        String childExecutionId
) {

    AgentChildRuntimeUnavailableDetails(String target, UUID parentExecutionId, UUID childExecutionId) {
        this(
                target == null ? "" : target,
                id(parentExecutionId),
                id(childExecutionId)
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId);
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, childExecutionId);
        details.put("childRuntimeUnavailable", true);
        details.put("legacyChildFallbackRemoved", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
