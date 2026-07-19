package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для наблюдения, которое останавливает побочный эффект до подтверждения.
 */
public record AgentRuntimeApprovalRequiredTraceDetails(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        PendingApproval approval,
        Map<String, Object> extraDetails
) {

    public AgentRuntimeApprovalRequiredTraceDetails {
        extraDetails = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(extraDetails)
        );
    }

    public static AgentRuntimeApprovalRequiredTraceDetails from(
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

    public Map<String, Object> toMap() {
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
        String riskLevel = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                capability.metadata().get("riskLevel")
        );
        if (!riskLevel.isBlank()) {
            details.put("riskLevel", AgentRuntimeRedactor.redactText(riskLevel));
        }
        String approvalGoal = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.value("goal"),
                arguments.value("objective"),
                arguments.value("intent"),
                decision.rationale()
        );
        if (!approvalGoal.isBlank()) {
            details.put("approvalGoal", AgentRuntimeRedactor.redactText(approvalGoal));
        }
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
