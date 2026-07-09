package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель трассы для запрета делегирования дочерним листовым агентом.
 */
record AgentDelegationPolicyBlockedTraceDetails(
        AgentRuntimeDecision decision,
        UUID parentExecutionId,
        boolean background,
        boolean parallel,
        List<String> restrictedActions
) {

    AgentDelegationPolicyBlockedTraceDetails {
        restrictedActions = List.copyOf(restrictedActions == null ? List.of() : restrictedActions);
    }

    static AgentDelegationPolicyBlockedTraceDetails from(
            AgentRuntimeDecision decision,
            UUID parentExecutionId,
            boolean background,
            boolean parallel,
            List<String> restrictedActions
    ) {
        return new AgentDelegationPolicyBlockedTraceDetails(
                decision,
                parentExecutionId,
                background,
                parallel,
                restrictedActions
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("delegationPolicyBlocked", true);
        details.put("blockedAction", decision == null || decision.type() == null
                ? "DELEGATE_TASK"
                : decision.type().name());
        details.put("currentRole", AgentDelegationPolicy.ROLE_LEAF);
        details.put(AgentRuntimeContextKeys.TARGET, safeTarget());
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId == null ? "" : parentExecutionId.toString());
        details.put("background", background);
        details.put("parallel", parallel);
        details.put("leafRestrictedActions", restrictedActions);
        details.put("rawPromptIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private String safeTarget() {
        if (decision == null) {
            return "";
        }
        String target = stringValue(decision.target());
        return target.isBlank() ? "" : AgentRuntimeRedactor.redactText(target);
    }

    private String stringValue(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : text;
    }
}
