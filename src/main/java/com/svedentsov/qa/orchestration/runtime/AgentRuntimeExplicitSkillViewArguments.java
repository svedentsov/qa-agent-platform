package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Arguments для явной пользовательской команды `SKILL_VIEW`.
 */
record AgentRuntimeExplicitSkillViewArguments(String requestedTarget) {

    Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("explicitSkillView", true);
        arguments.put("requestedTarget", requestedTarget == null ? "" : requestedTarget);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
