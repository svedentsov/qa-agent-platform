package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали события трассы для возврата результата фоновой дочерней задачи в чат.
 */
record AgentBackgroundChildResultReentryTraceDetails(
        AgentRuntimeState state,
        UUID parentExecutionId,
        UUID childExecutionId,
        UUID asyncDelegationHandleId,
        String target,
        AgentRuntimeObservation observation,
        AgentBackgroundChildResultReentryPayload payload
) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("asyncDelegationHandleId", id(asyncDelegationHandleId));
        details.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, parentTraceId());
        details.put("status", observation == null || observation.status() == null ? "" : observation.status().name());
        details.put("summaryLength", observation == null ? 0 : length(observation.summary()));
        details.put("contentLength", payload == null ? 0 : length(payload.content()));
        details.put("background", true);
        details.put("subtaskLength", payload == null ? 0 : length(payload.subtask()));
        return AgentRuntimeRedactor.redactNullableMap(details);
    }

    private String parentTraceId() {
        return state == null || state.context() == null || state.context().traceId() == null
                ? ""
                : state.context().traceId();
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
