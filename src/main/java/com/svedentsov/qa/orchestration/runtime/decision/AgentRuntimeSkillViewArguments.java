package com.svedentsov.qa.orchestration.runtime.decision;

/**
 * Нормализованные аргументы действия агентской среды {@code SKILL_VIEW}.
 *
 * <p>Целевой навык может прийти как {@link AgentRuntimeDecision#target()} или
 * как один из совместимых с устаревшими формами ключей {@code id/skillId/name}. Этот record
 * удерживает логику псевдонимов на входной границе исполнителя.</p>
 */
public record AgentRuntimeSkillViewArguments(String target) {

    public static AgentRuntimeSkillViewArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeSkillViewArguments(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                decision == null ? null : decision.target(),
                arguments.value("id"),
                arguments.value("skillId"),
                arguments.value("name")
        ));
    }
}
