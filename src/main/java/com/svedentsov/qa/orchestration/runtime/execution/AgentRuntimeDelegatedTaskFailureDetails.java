package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали контролируемых отказов {@code DELEGATE_TASK} на уровне шлюза выполнения.
 */
public record AgentRuntimeDelegatedTaskFailureDetails(
        String decisionType,
        String target,
        List<String> targets,
        Boolean parallel,
        Boolean requiresApproval
) {

    public AgentRuntimeDelegatedTaskFailureDetails {
        decisionType = redactNullableText(decisionType);
        target = redactNullableText(target);
        targets = targets == null ? null : targets.stream()
                .map(AgentRuntimeDelegatedTaskFailureDetails::redactNullableText)
                .toList();
    }

    public static AgentRuntimeDelegatedTaskFailureDetails missingTarget() {
        return new AgentRuntimeDelegatedTaskFailureDetails("DELEGATE_TASK", null, null, null, null);
    }

    public static AgentRuntimeDelegatedTaskFailureDetails targetUnavailable(String target) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, null, null, null);
    }

    public static AgentRuntimeDelegatedTaskFailureDetails parallelTargetUnavailable(String target, List<String> targets) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, targets, true, null);
    }

    public static AgentRuntimeDelegatedTaskFailureDetails parallelTargetRequiresApproval(String target, List<String> targets) {
        return new AgentRuntimeDelegatedTaskFailureDetails(null, target, targets, true, true);
    }

    public Map<String, Object> toMap() {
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
