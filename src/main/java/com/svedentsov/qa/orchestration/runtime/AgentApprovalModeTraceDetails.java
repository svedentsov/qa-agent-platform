package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали трассы для результата нормализации режима подтверждений.
 */
record AgentApprovalModeTraceDetails(
        String requestedMode,
        String effectiveMode,
        boolean requiresManualApproval,
        boolean warning,
        String reason
) {

    public AgentApprovalModeTraceDetails {
        requestedMode = safeText(requestedMode);
        effectiveMode = safeText(effectiveMode);
        reason = safeText(reason);
    }

    static AgentApprovalModeTraceDetails from(String requestedMode, AgentApprovalModeSafety.ApprovalModeDecision decision) {
        return new AgentApprovalModeTraceDetails(
                requestedMode == null ? "" : requestedMode,
                decision.effectiveMode(),
                decision.requiresManualApproval(),
                decision.warning(),
                decision.reason()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requestedMode", requestedMode);
        details.put("effectiveMode", effectiveMode);
        details.put("requiresManualApproval", requiresManualApproval);
        details.put("warning", warning);
        details.put("reason", reason);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }
}
