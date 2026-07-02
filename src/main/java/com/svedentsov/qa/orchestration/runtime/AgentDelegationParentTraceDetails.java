package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель трассы для роли родителя и дочернего агента при делегировании.
 */
record AgentDelegationParentTraceDetails(
        boolean background,
        boolean parallel
) {

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("parentRole", AgentDelegationPolicy.ROLE_ORCHESTRATOR);
        metadata.put("childRole", AgentDelegationPolicy.ROLE_LEAF);
        metadata.put("childToolsetProfile", "read_only_child");
        metadata.put("background", background);
        metadata.put("parallel", parallel);
        metadata.put("rawPromptIncluded", false);
        return AgentRuntimeImmutableMaps.copyNullableValues(metadata);
    }
}
