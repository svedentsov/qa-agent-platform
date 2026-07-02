package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали контролируемых отказов {@code DELEGATE_TASK} на уровне шлюза выполнения.
 */
record AgentRuntimeDelegatedTaskFailureDetails(
        String decisionType,
        String target,
        List<String> targets,
        Boolean parallel,
        Boolean requiresApproval
) {

    AgentRuntimeDelegatedTaskFailureDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        targets = targets == null ? null : targets.stream()
                .map(AgentRuntimeDelegatedTaskFailureDetails::redactNullableText)
                .toList();
    }

    static AgentRuntimeDelegatedTaskFailureDetails missingTarget() {
        return new AgentRuntimeDelegatedTaskFailureDetails("DELEGATE_TASK", null, null, null, null);
    }

    static AgentRuntimeDelegatedTaskFailureDetails targetUnavailable(String target) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, null, null, null);
    }

    static AgentRuntimeDelegatedTaskFailureDetails parallelTargetUnavailable(String target, List<String> targets) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, targets, true, null);
    }

    static AgentRuntimeDelegatedTaskFailureDetails parallelTargetRequiresApproval(String target, List<String> targets) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, targets, true, true);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "target", target);
        if (targets != null) {
            details.put("targets", targets);
        }
        putIfPresent(details, "parallel", parallel);
        putIfPresent(details, "requiresApproval", requiresApproval);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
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
