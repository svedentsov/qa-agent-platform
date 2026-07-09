package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Arguments для явной пользовательской команды `SKILL_VIEW`.
 */
public record AgentRuntimeExplicitSkillViewArguments(String requestedTarget) {

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("explicitSkillView", true);
        arguments.put("requestedTarget", requestedTarget == null ? "" : requestedTarget);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
