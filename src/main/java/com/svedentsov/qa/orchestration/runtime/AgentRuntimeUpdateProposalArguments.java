package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Нормализованные аргументы возможности предложения изменений агентской среды.
 *
 * <p>Planner может использовать разные alias-ключи для цели памяти, цели навыка,
 * summary и rationale. Этот bridge удерживает stringly-typed чтение на входной
 * границе, а исполнитель работает с готовыми значениями.</p>
 */
record AgentRuntimeUpdateProposalArguments(
        AgentRuntimeDecision decision,
        AgentRuntimeDecisionArgumentsSnapshot arguments,
        Map<String, Object> payload
) {

    AgentRuntimeUpdateProposalArguments {
        arguments = arguments == null ? new AgentRuntimeDecisionArgumentsSnapshot(Map.of()) : arguments;
        payload = AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    static AgentRuntimeUpdateProposalArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeUpdateProposalArguments(
                decision,
                arguments,
                arguments.values()
        );
    }

    String memoryTargetRef() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("targetRef"),
                arguments.stringValue("scope"),
                "memory:user"
        );
    }

    String memorySummary() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("summary"),
                "Агентский режим предложил обновление долговременной памяти."
        );
    }

    String skillTargetRef() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                decision == null ? null : decision.target(),
                arguments.stringValue("skillId"),
                arguments.stringValue("id"),
                arguments.stringValue("name"),
                "skill:new"
        );
    }

    String skillSummary() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("summary"),
                "Агентский режим предложил обновление навыка."
        );
    }

    String rationale() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                decision == null ? null : decision.rationale(),
                arguments.stringValue("rationale")
        );
    }
}
