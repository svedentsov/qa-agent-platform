package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Типизированный список целей для параллельного делегирования.
 *
 * <p>Класс оставляет прежние входные формы планировщика: массив строк, строку с разделителями,
 * массив объектов с полями {@code target}/{@code name}/{@code agent} и одиночный {@code target}
 * решения как резервный сценарий. Наружу возвращается неизменяемый список уже очищенных имен подагентов.</p>
 */
public final record AgentParallelDelegationTargets(List<String> values) {

    public AgentParallelDelegationTargets {
        values = values == null ? List.of() : values.stream()
                .filter(AgentParallelDelegationTargets::hasText)
                .map(String::trim)
                .toList();
    }

    public static AgentParallelDelegationTargets from(AgentRuntimeDecision decision) {
        List<String> targets = new ArrayList<>();
        if (decision != null) {
            AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
            addTargets(targets, arguments.value("targets"));
            addTargets(targets, arguments.value("targetAgents"));
            addTargets(targets, arguments.value("subagents"));
            addTargets(targets, arguments.value("agents"));
            if (targets.isEmpty() && hasText(decision.target())) {
                targets.add(decision.target());
            }
        }
        return new AgentParallelDelegationTargets(targets);
    }

    public int size() {
        return values.size();
    }

    public String get(int index) {
        return values.get(index);
    }

    public List<String> asList() {
        return values;
    }

    public boolean exceeds(int maxParallelDelegations) {
        return values.size() > maxParallelDelegations;
    }

    private static void addTargets(List<String> targets, Object raw) {
        if (raw == null) {
            return;
        }
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                addTargets(targets, item);
            }
            return;
        }
        if (raw instanceof Map<?, ?> map) {
            addTargets(targets, map.get("target"));
            addTargets(targets, map.get("name"));
            addTargets(targets, map.get("agent"));
            return;
        }
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(raw);
        if (!hasText(text)) {
            return;
        }
        for (String token : text.split("\\s*(?:,|;|\\||\\band\\b)\\s*")) {
            if (hasText(token)) {
                targets.add(token.trim());
            }
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
