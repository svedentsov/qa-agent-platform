package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали контролируемых отказов шлюза выполнения.
 */
final record AgentCapabilityExecutionFailureDetails(
        String approvalId,
        String decisionType
) {

    AgentCapabilityExecutionFailureDetails {
        approvalId = redactNullableText(approvalId);
        decisionType = redactNullableText(decisionType);
    }

    static AgentCapabilityExecutionFailureDetails empty() {
        return new AgentCapabilityExecutionFailureDetails(null, null);
    }

    static AgentCapabilityExecutionFailureDetails unsupportedDecision(AgentRuntimeDecisionType decisionType) {
        return new AgentCapabilityExecutionFailureDetails(null, decisionType == null ? "" : decisionType.name());
    }

    static AgentCapabilityExecutionFailureDetails approvedDecisionMissing(String approvalId) {
        return new AgentCapabilityExecutionFailureDetails(nullToEmpty(approvalId), null);
    }

    static AgentCapabilityExecutionFailureDetails approvedUnsupported(
            String approvalId,
            AgentRuntimeDecisionType decisionType
    ) {
        return new AgentCapabilityExecutionFailureDetails(
                nullToEmpty(approvalId),
                decisionType == null ? "" : decisionType.name()
        );
    }

    Map<String, Object> toMap() {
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
