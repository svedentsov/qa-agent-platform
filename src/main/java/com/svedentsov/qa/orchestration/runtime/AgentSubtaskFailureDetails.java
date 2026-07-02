package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали контролируемых отказов синхронного делегирования подагенту.
 */
final record AgentSubtaskFailureDetails(
        String decisionType,
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        Integer delegationDepth,
        Integer maxDelegationDepth,
        String errorType
) {

    static AgentSubtaskFailureDetails missingTarget() {
        return new AgentSubtaskFailureDetails("DELEGATE_TASK", null, null, null, null, null, null);
    }

    static AgentSubtaskFailureDetails maxDepth(
            String target,
            UUID parentExecutionId,
            int delegationDepth,
            int maxDelegationDepth
    ) {
        return new AgentSubtaskFailureDetails(
                null,
                target,
                parentExecutionId,
                null,
                delegationDepth,
                maxDelegationDepth,
                null
        );
    }

    static AgentSubtaskFailureDetails childExecutionError(
            String target,
            UUID parentExecutionId,
            UUID childExecutionId,
            Throwable error
    ) {
        return new AgentSubtaskFailureDetails(
                null,
                target,
                parentExecutionId,
                childExecutionId,
                null,
                null,
                error == null ? null : error.getClass().getSimpleName()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, AgentRuntimeContextKeys.TARGET, safeTarget(target));
        if (parentExecutionId != null) {
            details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId.toString());
        }
        if (childExecutionId != null) {
            details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, childExecutionId.toString());
        }
        putIfPresent(details, "delegationDepth", delegationDepth);
        putIfPresent(details, "maxDelegationDepth", maxDelegationDepth);
        putIfPresent(details, "errorType", errorType);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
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
