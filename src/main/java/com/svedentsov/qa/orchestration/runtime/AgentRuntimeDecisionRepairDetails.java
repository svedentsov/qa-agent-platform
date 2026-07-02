package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные детали для сигналов восстановления при разборе решения планировщика.
 */
record AgentRuntimeDecisionRepairDetails(
        String repairCode,
        Boolean deterministicFailure,
        String error,
        String rawResponsePreview
) {

    AgentRuntimeDecisionRepairDetails {
        repairCode = redactNullableText(repairCode);
        error = redactNullableText(error);
        rawResponsePreview = redactNullableText(rawResponsePreview);
    }

    static AgentRuntimeDecisionRepairDetails contentPolicyBlock(String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(
                "CONTENT_POLICY_BLOCK",
                true,
                null,
                rawResponsePreview
        );
    }

    static AgentRuntimeDecisionRepairDetails invalidDecisionObject(String error, String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(null, null, error, rawResponsePreview);
    }

    static AgentRuntimeDecisionRepairDetails invalidJson(Throwable error, String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(null, null, AgentRuntimeLogSanitizer.errorSummary(error), rawResponsePreview);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "repairCode", repairCode);
        putIfPresent(details, "deterministicFailure", deterministicFailure);
        putIfPresent(details, "error", error);
        putIfPresent(details, "rawResponsePreview", rawResponsePreview);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
