package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали контролируемых отказов шлюза выполнения.
 */
public final record AgentCapabilityExecutionFailureDetails(
        String approvalId,
        String decisionType
) {

    public AgentCapabilityExecutionFailureDetails {
        approvalId = redactNullableText(approvalId);
        decisionType = redactNullableText(decisionType);
    }

    public static AgentCapabilityExecutionFailureDetails empty() {
        return new AgentCapabilityExecutionFailureDetails(null, null);
    }

    public static AgentCapabilityExecutionFailureDetails unsupportedDecision(AgentRuntimeDecisionType decisionType) {
        return new AgentCapabilityExecutionFailureDetails(null, decisionType == null ? "" : decisionType.name());
    }

    public static AgentCapabilityExecutionFailureDetails approvedDecisionMissing(String approvalId) {
        return new AgentCapabilityExecutionFailureDetails(nullToEmpty(approvalId), null);
    }

    public static AgentCapabilityExecutionFailureDetails approvedUnsupported(
            String approvalId,
            AgentRuntimeDecisionType decisionType
    ) {
        return new AgentCapabilityExecutionFailureDetails(
                nullToEmpty(approvalId),
                decisionType == null ? "" : decisionType.name()
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "approvalId", approvalId);
        putIfPresent(details, "decisionType", decisionType);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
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
