package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для наблюдения, которое останавливает побочный эффект до подтверждения.
 */
record AgentRuntimeApprovalRequiredTraceDetails(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        PendingApproval approval,
        Map<String, Object> extraDetails
) {

    AgentRuntimeApprovalRequiredTraceDetails {
        extraDetails = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(extraDetails)
        );
    }

    static AgentRuntimeApprovalRequiredTraceDetails from(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            PendingApproval approval,
            Map<String, Object> extraDetails
    ) {
        return new AgentRuntimeApprovalRequiredTraceDetails(
                capability,
                decision,
                state,
                taskId,
                approval,
                extraDetails
        );
    }

    Map<String, Object> toMap() {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        Map<String, Object> details = new LinkedHashMap<>(extraDetails);
        details.put("approvalRequired", true);
        details.put("sideEffectBlocked", true);
        details.put("approvalId", AgentRuntimeRedactor.redactText(approval.getId()));
        details.put("approvalStatus", approval.getStatus() == null ? "PENDING" : approval.getStatus().name());
        details.put("target", AgentRuntimeRedactor.redactText(capability.name()));
        details.put("capabilityType", capability.type().name());
        details.put("decisionType", decision.type().name());
        details.put("requiresApproval", capability.requiresApproval());
        if (approval.getExpiresAt() != null) {
            details.put("expiresAt", approval.getExpiresAt().toString());
        }
        if (taskId != null) {
            details.put("taskId", taskId.toString());
        }
        if (state != null && state.request() != null && state.request().sessionId() != null) {
            details.put("sessionId", state.request().sessionId().toString());
        }
        details.put("argumentKeys", AgentRuntimeRedactor.redactValue("argumentKeys", arguments.keys()));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }
}
