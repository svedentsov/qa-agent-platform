package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Arguments для явной пользовательской команды `DELEGATE_TASK`.
 */
record AgentRuntimeExplicitDelegationArguments(
        String query,
        Integer approvalTtlSeconds,
        String approver,
        Integer runtimeHoldMs,
        boolean backgroundRequested,
        boolean parallelRequested,
        List<String> targets
) {

    Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        if (approvalTtlSeconds != null) {
            arguments.put("approvalTtlSeconds", approvalTtlSeconds);
        }
        if (approver != null) {
            arguments.put("approver", approver);
        }
        if (runtimeHoldMs != null) {
            arguments.put("runtimeHoldMs", runtimeHoldMs);
        }
        if (backgroundRequested) {
            arguments.put("background", true);
            arguments.put("resultReentry", true);
        }
        arguments.put("explicitDelegation", true);
        if (parallelRequested) {
            arguments.put("parallel", true);
            arguments.put("targets", safeTargets());
        }
        arguments.put("subtask", query);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(arguments);
    }

    private List<String> safeTargets() {
        return targets == null ? List.of() : List.copyOf(targets);
    }
}
