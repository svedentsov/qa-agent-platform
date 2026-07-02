package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Одна проверка replay fixture, сериализуемая в прежний JSON object с полями type/expected.
 */
record AgentRuntimeTrajectoryRegressionAssertion(String type, Object expected) {

    public AgentRuntimeTrajectoryRegressionAssertion {
        type = type == null ? null : AgentRuntimeRedactor.redactText(type);
        expected = expected == null ? null : AgentRuntimeRedactor.redactValue("expected", expected);
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("expected", expected);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }
}
