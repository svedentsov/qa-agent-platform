package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Map;

/**
 * Нормализованные аргументы возможности предложения изменений агентской среды.
 *
 * <p>Planner может использовать разные alias-ключи для цели памяти, цели навыка,
 * summary и rationale. Этот bridge удерживает stringly-typed чтение на входной
 * границе, а исполнитель работает с готовыми значениями.</p>
 */
public record AgentRuntimeUpdateProposalArguments(
        AgentRuntimeDecision decision,
        AgentRuntimeDecisionArgumentsSnapshot arguments,
        Map<String, Object> payload
) {

    public AgentRuntimeUpdateProposalArguments {
        arguments = arguments == null ? new AgentRuntimeDecisionArgumentsSnapshot(Map.of()) : arguments;
        payload = AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    public static AgentRuntimeUpdateProposalArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeUpdateProposalArguments(
                decision,
                arguments,
                arguments.values()
        );
    }

    public String memoryTargetRef() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("targetRef"),
                arguments.stringValue("scope"),
                "memory:user"
        );
    }

    public String memorySummary() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("summary"),
                "Агентский режим предложил обновление долговременной памяти."
        );
    }

    public String skillTargetRef() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                decision == null ? null : decision.target(),
                arguments.stringValue("skillId"),
                arguments.stringValue("id"),
                arguments.stringValue("name"),
                "skill:new"
        );
    }

    public String skillSummary() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("summary"),
                "Агентский режим предложил обновление навыка."
        );
    }

    public String rationale() {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                decision == null ? null : decision.rationale(),
                arguments.stringValue("rationale")
        );
    }
}
