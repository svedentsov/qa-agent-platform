package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали отказа сохранять временную память текущего хода.
 */
record AgentRuntimeTransientMemoryDetails(Integer answerLength, Integer requestLength, boolean decisionDetails) {

    static AgentRuntimeTransientMemoryDetails decision() {
        return new AgentRuntimeTransientMemoryDetails(null, null, true);
    }

    static AgentRuntimeTransientMemoryDetails observation(AgentRuntimeState state) {
        return new AgentRuntimeTransientMemoryDetails(null, requestLength(state), false);
    }

    static AgentRuntimeTransientMemoryDetails finalAnswer(String answer) {
        return new AgentRuntimeTransientMemoryDetails(answer == null ? 0 : answer.length(), null, false);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        if (decisionDetails) {
            details.put("type", AgentRuntimeDecisionType.FINAL_ANSWER.name());
        }
        putIfPresent(details, "answerLength", answerLength);
        if (decisionDetails || answerLength != null) {
            details.put("transientMemoryRefusal", true);
        }
        details.put("memoryWriteRefused", true);
        if (requestLength != null) {
            details.put("reason", "transient_todo");
            details.put("proposalCreated", false);
            details.put("requestLength", requestLength);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static int requestLength(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? "" : state.request().query();
        return query == null ? 0 : query.length();
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }
}
