package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Определяет, может ли режим предлагать или выполнять изменения persistent memory и skills.
 *
 * <p>Безопасный default для платформы - только review-only предложения. Прямые мутации
 * памяти и навыков должны оставаться запрещенными, пока для них не появится отдельный
 * доверенный workflow и аудит.</p>
 */
public record ModeMutationPolicy(
    boolean allowMemoryProposals,
    boolean allowSkillUpdateProposals,
    boolean allowDirectMemoryMutation,
    boolean allowDirectSkillMutation
) {

    public static ModeMutationPolicy proposalsOnly() {
        return new ModeMutationPolicy(true, true, false, false);
    }

    public static ModeMutationPolicy disabled() {
        return new ModeMutationPolicy(false, false, false, false);
    }
}
