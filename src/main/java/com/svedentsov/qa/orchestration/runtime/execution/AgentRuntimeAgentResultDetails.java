package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.agent.AgentResult;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали результата прямого вызова системного или инструментального агента.
 */
public final record AgentRuntimeAgentResultDetails(
        String agentName,
        String status,
        String summary,
        Map<String, Object> resultDetails
) {

    public AgentRuntimeAgentResultDetails {
        agentName = AgentRuntimeRedactor.redactText(agentName);
        status = AgentRuntimeRedactor.redactText(status);
        summary = AgentRuntimeRedactor.redactText(summary);
        resultDetails = resultDetails == null
                ? null
                : AgentRuntimeRedactor.redactNullableMap(
                        AgentRuntimeImmutableMaps.copyNestedNullableValues(resultDetails)
                );
    }

    public static AgentRuntimeAgentResultDetails from(AgentResult result) {
        return new AgentRuntimeAgentResultDetails(
                result.agentName(),
                result.status() == null ? null : result.status().name(),
                result.summary(),
                result.details()
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "agentName", agentName);
        putIfPresent(details, "status", status);
        putIfPresent(details, "summary", summary);
        if (resultDetails != null) {
            details.put("resultDetails", resultDetails);
            putIfPresent(details, "approvalId", resultDetails.get("approvalId"));
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
