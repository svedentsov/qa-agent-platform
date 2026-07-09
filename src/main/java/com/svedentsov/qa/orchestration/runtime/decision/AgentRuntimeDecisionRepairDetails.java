package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные детали для сигналов восстановления при разборе решения планировщика.
 */
public record AgentRuntimeDecisionRepairDetails(
        String repairCode,
        Boolean plannerFailure,
        String error,
        String rawResponsePreview
) {

    public AgentRuntimeDecisionRepairDetails {
        repairCode = redactNullableText(repairCode);
        error = redactNullableText(error);
        rawResponsePreview = redactNullableText(rawResponsePreview);
    }

    public static AgentRuntimeDecisionRepairDetails contentPolicyBlock(String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(
                "CONTENT_POLICY_BLOCK",
                true,
                null,
                rawResponsePreview
        );
    }

    public static AgentRuntimeDecisionRepairDetails invalidDecisionObject(String error, String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(null, null, error, rawResponsePreview);
    }

    public static AgentRuntimeDecisionRepairDetails invalidJson(Throwable error, String rawResponsePreview) {
        return new AgentRuntimeDecisionRepairDetails(null, null, AgentRuntimeLogSanitizer.errorSummary(error), rawResponsePreview);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "repairCode", repairCode);
        putIfPresent(details, "plannerFailure", plannerFailure);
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
