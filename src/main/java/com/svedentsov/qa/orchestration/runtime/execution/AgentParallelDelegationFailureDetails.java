package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Детали контролируемых отказов параллельной делегации до запуска дочерних агентских сред.
 */
public final record AgentParallelDelegationFailureDetails(
        String decisionType,
        boolean parallel,
        Integer targetCount,
        Integer maxParallelDelegations,
        List<String> targets,
        UUID parentExecutionId,
        Integer delegationDepth,
        Integer maxDelegationDepth
) {

    public AgentParallelDelegationFailureDetails {
        targetCount = targetCount == null ? null : Math.max(0, targetCount);
        targets = targets == null ? null : List.copyOf(targets);
    }

    public static AgentParallelDelegationFailureDetails insufficientTargets(int targetCount) {
        return new AgentParallelDelegationFailureDetails(
                "DELEGATE_TASK",
                true,
                targetCount,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AgentParallelDelegationFailureDetails tooManyTargets(int targetCount, int maxParallelDelegations) {
        return new AgentParallelDelegationFailureDetails(
                "DELEGATE_TASK",
                true,
                targetCount,
                maxParallelDelegations,
                null,
                null,
                null,
                null
        );
    }

    public static AgentParallelDelegationFailureDetails maxDepth(
            List<String> targets,
            UUID parentExecutionId,
            int delegationDepth,
            int maxDelegationDepth
    ) {
        return new AgentParallelDelegationFailureDetails(
                null,
                true,
                null,
                null,
                targets,
                parentExecutionId,
                delegationDepth,
                maxDelegationDepth
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        if (targets != null) {
            details.put("targets", targets.stream()
                    .map(AgentParallelDelegationFailureDetails::safeTarget)
                    .toList());
        }
        if (parentExecutionId != null) {
            details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId.toString());
        }
        putIfPresent(details, "delegationDepth", delegationDepth);
        putIfPresent(details, "maxDelegationDepth", maxDelegationDepth);
        details.put("parallel", parallel);
        putIfPresent(details, "targetCount", targetCount);
        putIfPresent(details, "maxParallelDelegations", maxParallelDelegations);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeTarget(String value) {
        return value == null || value.isBlank() ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }
}
