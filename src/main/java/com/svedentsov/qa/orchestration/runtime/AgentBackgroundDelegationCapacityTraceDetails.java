package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для отказа фонового делегирования из-за лимита емкости.
 */
record AgentBackgroundDelegationCapacityTraceDetails(
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        AgentAsyncDelegationRegistry.Registration registration
) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("background", true);
        details.put("capacityDecision", "REJECTED");
        details.put("asyncDelegationStatus", AgentAsyncDelegationRegistry.Status.REJECTED.name());
        details.put("rejectionReason", AgentRuntimeRedactor.redactText(registration == null ? "UNKNOWN" : registration.rejectionReason()));
        details.put("rawPromptIncluded", false);
        if (registration != null && registration.entry() != null) {
            details.put("asyncDelegationHandleId", registration.entry().handleId().toString());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }
}
