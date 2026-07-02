package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали контролируемых отказов фоновой делегации до регистрации долговременного дескриптора.
 */
final record AgentBackgroundDelegationFailureDetails(
        String decisionType,
        String target,
        UUID parentExecutionId,
        Integer delegationDepth,
        Integer maxDelegationDepth
) {

    static AgentBackgroundDelegationFailureDetails missingTarget() {
        return new AgentBackgroundDelegationFailureDetails("DELEGATE_TASK", null, null, null, null);
    }

    static AgentBackgroundDelegationFailureDetails maxDepth(
            String target,
            UUID parentExecutionId,
            int delegationDepth,
            int maxDelegationDepth
    ) {
        return new AgentBackgroundDelegationFailureDetails(
                null,
                target,
                parentExecutionId,
                delegationDepth,
                maxDelegationDepth
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, AgentRuntimeContextKeys.TARGET, safeTarget(target));
        if (parentExecutionId != null) {
            details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId.toString());
        }
        putIfPresent(details, "delegationDepth", delegationDepth);
        putIfPresent(details, "maxDelegationDepth", maxDelegationDepth);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeTarget(String value) {
        return value == null || value.isBlank() ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }
}
