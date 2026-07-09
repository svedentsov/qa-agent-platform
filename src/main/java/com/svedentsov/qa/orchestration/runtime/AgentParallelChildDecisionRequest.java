package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная заготовка решения для одной дочерней агентской среды внутри параллельной делегации.
 *
 * <p>Сохраняет исходные arguments родительского решения и добавляет служебные признаки
 * параллельного запуска в одном месте. Это удерживает контракт дочерней агентской среды стабильным
 * и убирает ручную сборку {@code Map} из orchestration-сервиса.</p>
 */
final record AgentParallelChildDecisionRequest(
        AgentRuntimeDecision parentDecision,
        String target,
        int childIndex,
        int targetCount,
        String childSubtask
) {

    static AgentParallelChildDecisionRequest from(
            AgentRuntimeDecision decision,
            AgentDelegationTextSanitizer textSanitizer,
            String target,
            int childIndex,
            int targetCount
    ) {
        return new AgentParallelChildDecisionRequest(
                decision,
                target,
                childIndex,
                targetCount,
                childSubtask(decision, textSanitizer, target, childIndex)
        );
    }

    AgentRuntimeDecision toDecision() {
        Map<String, Object> arguments = new LinkedHashMap<>(
                AgentRuntimeDecisionArgumentsSnapshot.from(parentDecision).values()
        );
        arguments.put("parallel", true);
        arguments.put("parallelChildIndex", childIndex);
        arguments.put("parallelTargetCount", targetCount);
        arguments.put("parallelTarget", target);
        if (hasText(childSubtask)) {
            arguments.put("subtask", childSubtask);
        }
        return AgentRuntimeDecision.delegateTask(
                target,
                arguments,
                parentDecision == null ? "Параллельная делегированная подзадача" : parentDecision.rationale()
        );
    }

    private static String childSubtask(
            AgentRuntimeDecision decision,
            AgentDelegationTextSanitizer textSanitizer,
            String target,
            int index
    ) {
        String childSubtask = AgentParallelChildSubtasks.from(decision).childSubtask(target, index);
        if (childSubtask != null) {
            return childSubtask;
        }
        return textSanitizer == null ? "" : textSanitizer.sanitizedSubtask(decision, null);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
