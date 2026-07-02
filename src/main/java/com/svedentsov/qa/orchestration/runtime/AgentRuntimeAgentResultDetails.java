package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentResult;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали результата прямого вызова системного или инструментального агента.
 */
final record AgentRuntimeAgentResultDetails(
        String agentName,
        String status,
        String summary,
        Map<String, Object> resultDetails
) {

    AgentRuntimeAgentResultDetails {
        agentName = AgentRuntimeRedactor.redactText(agentName);
        status = AgentRuntimeRedactor.redactText(status);
        summary = AgentRuntimeRedactor.redactText(summary);
        resultDetails = resultDetails == null
                ? null
                : AgentRuntimeRedactor.redactNullableMap(
                        AgentRuntimeImmutableMaps.copyNestedNullableValues(resultDetails)
                );
    }

    static AgentRuntimeAgentResultDetails from(AgentResult result) {
        return new AgentRuntimeAgentResultDetails(
                result.agentName(),
                result.status() == null ? null : result.status().name(),
                result.summary(),
                result.details()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "agentName", agentName);
        putIfPresent(details, "status", status);
        putIfPresent(details, "summary", summary);
        if (resultDetails != null) {
            details.put("resultDetails", resultDetails);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
