package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированная модель трассы результата одного параллельно делегированного дочернего агента.
 */
record AgentParallelDelegationChildTraceDetails(AgentRuntimeObservation observation) {

    private static final List<String> COPIED_DETAIL_KEYS = List.of(
            "target",
            "childExecutionId",
            "trajectoryExecutionId",
            "childRuntime",
            "fallback",
            "lastCapabilityName",
            "parallelChildIndex",
            "hasVerifiableHandle",
            "verifiableHandleKeys"
    );

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        String summary = observation == null ? "" : AgentRuntimeRedactor.redactText(observation.summary());
        result.put("capabilityName", observation == null ? "" : AgentRuntimeRedactor.redactText(observation.capabilityName()));
        result.put("status", observation == null || observation.status() == null ? "" : observation.status().name());
        result.put("summary", summary);
        result.put("summaryLength", length(summary));
        for (String key : COPIED_DETAIL_KEYS) {
            copyDetail(result, key);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private void copyDetail(Map<String, Object> target, String key) {
        Object value = observation == null ? null : observation.details().get(key);
        if (value != null) {
            target.put(key, AgentRuntimeRedactor.redactValue(key, value));
        }
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
