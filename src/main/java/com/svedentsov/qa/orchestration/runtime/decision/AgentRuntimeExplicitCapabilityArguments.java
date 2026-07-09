package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Arguments для явных пользовательских команд `CALL_AGENT` и `CALL_PIPELINE`.
 */
public record AgentRuntimeExplicitCapabilityArguments(
        String query,
        Integer approvalTtlSeconds,
        String approver,
        Integer runtimeHoldMs,
        boolean backgroundRequested
) {

    public Map<String, Object> toMap() {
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
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
