package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные details для контролируемых отказов `SKILL_VIEW`.
 */
record AgentRuntimeSkillViewFailureDetails(
        String decisionType,
        String target,
        String ownerAgent,
        String skillId,
        String errorType
) {

    AgentRuntimeSkillViewFailureDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        ownerAgent = redactNullableText(ownerAgent);
        skillId = redactNullableText(skillId);
        errorType = redactNullableText(errorType);
    }

    static AgentRuntimeSkillViewFailureDetails missingTarget() {
        return new AgentRuntimeSkillViewFailureDetails("SKILL_VIEW", null, null, null, null);
    }

    static AgentRuntimeSkillViewFailureDetails unavailableTarget(String target) {
        return new AgentRuntimeSkillViewFailureDetails(null, target, null, null, null);
    }

    static AgentRuntimeSkillViewFailureDetails missingOwner(String target) {
        return new AgentRuntimeSkillViewFailureDetails(null, target, null, null, null);
    }

    static AgentRuntimeSkillViewFailureDetails serviceUnavailable(String target, String ownerAgent) {
        return new AgentRuntimeSkillViewFailureDetails(null, target, ownerAgent, null, null);
    }

    static AgentRuntimeSkillViewFailureDetails missingSkillId(String target, String ownerAgent) {
        return new AgentRuntimeSkillViewFailureDetails(null, target, ownerAgent, null, null);
    }

    static AgentRuntimeSkillViewFailureDetails skillResolutionMiss(String target, String skillId, String ownerAgent) {
        return new AgentRuntimeSkillViewFailureDetails(null, target, ownerAgent, skillId, null);
    }

    static AgentRuntimeSkillViewFailureDetails executionError(
            String target,
            String skillId,
            String ownerAgent,
            Throwable error
    ) {
        return new AgentRuntimeSkillViewFailureDetails(
                null,
                target,
                ownerAgent,
                skillId,
                error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "target", target);
        putIfPresent(details, "skillId", skillId);
        putIfPresent(details, "ownerAgent", ownerAgent);
        putIfPresent(details, "errorType", errorType);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
