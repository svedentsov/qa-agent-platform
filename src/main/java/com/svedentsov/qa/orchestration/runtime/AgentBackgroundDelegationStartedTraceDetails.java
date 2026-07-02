package com.svedentsov.qa.orchestration.runtime;

import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для успешного старта фоновой дочерней задачи.
 */
record AgentBackgroundDelegationStartedTraceDetails(
        AgentRuntimeState state,
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        AgentAsyncDelegationRegistry.Registration registration,
        boolean approvalSatisfied,
        @Nullable String approvalId
) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        AgentAsyncDelegationRegistry.Entry entry = registration == null ? null : registration.entry();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("asyncDelegationHandleId", entry == null ? "" : id(entry.handleId()));
        details.put("asyncDelegationStatus", entry == null || entry.status() == null ? "" : entry.status().name());
        details.put("capacityDecision", "ACCEPTED");
        details.put("notificationPolicy", "append_late_result_to_parent_chat");
        details.putAll(new AgentDelegationParentTraceDetails(true, false).toMap());
        details.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, parentTraceId(state));
        details.put("background", true);
        details.put("reentryExpected", true);
        details.put("approvalSatisfied", approvalSatisfied);
        if (approvalId != null && !approvalId.isBlank()) {
            details.put("approvalId", AgentRuntimeRedactor.redactText(approvalId));
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private String parentTraceId(AgentRuntimeState state) {
        return state == null || state.context() == null || state.context().traceId() == null
                ? ""
                : AgentRuntimeRedactor.redactText(state.context().traceId());
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
