package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.List;
import java.util.Map;

/**
 * Нормализует аргумент {@code subtasks} для параллельной делегации.
 *
 * <p>Планировщик может передать дочерние подзадачи списком, map по имени цели или
 * map по индексу. Этот record изолирует такие устаревшие формы от сборщика
 * дочернего решения.</p>
 */
record AgentParallelChildSubtasks(Object value) {

    static AgentParallelChildSubtasks from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentParallelChildSubtasks(arguments.value("subtasks"));
    }

    String childSubtask(String target, int index) {
        if (value instanceof Map<?, ?> map) {
            Object byTarget = map.get(target);
            if (byTarget != null) {
                return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(byTarget);
            }
            Object byIndex = map.get(Integer.toString(index));
            if (byIndex != null) {
                return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(byIndex);
            }
        }
        if (value instanceof List<?> list && index >= 0 && index < list.size()) {
            return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(list.get(index));
        }
        return null;
    }
}
