package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

/**
 * Формирует пользовательский финальный ответ из последнего наблюдения агентской среды.
 *
 * <p>Класс держит единый порядок выбора текста для обычных ответов,
 * видимых провайдеру ответов и специальных результатов {@code SESSION_SEARCH}/{@code SKILL_VIEW},
 * чтобы резервный планировщик и детерминированная политика не расходились в поведении.</p>
 */
final class AgentRuntimeObservationAnswerFormatter {

    private static final String SESSION_SEARCH = "SESSION_SEARCH";
    private static final String SKILL_VIEW = "SKILL_VIEW";

    private AgentRuntimeObservationAnswerFormatter() {
    }

    static AgentRuntimeDecision finalAnswer(AgentRuntimeObservation observation) {
        return AgentRuntimeDecision.finalAnswer(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(userVisibleContent(observation), ""));
    }

    static AgentRuntimeDecision explicitSessionSearchAnswer(AgentRuntimeObservation observation) {
        String content = plannerVisibleContent(observation);
        if (!hasText(content)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer("Результат поиска по сессии:\n" + content);
    }

    static AgentRuntimeDecision explicitSkillViewAnswer(AgentRuntimeObservation observation) {
        String content = userVisibleContent(observation);
        if (!hasText(content)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer("Результат просмотра навыка:\n" + content);
    }

    static boolean isSessionSearchObservation(AgentRuntimeObservation observation) {
        return observation != null && SESSION_SEARCH.equals(observation.capabilityName());
    }

    static boolean isSkillViewObservation(AgentRuntimeObservation observation) {
        return observation != null && SKILL_VIEW.equals(observation.capabilityName());
    }

    static String plannerVisibleContent(AgentRuntimeObservation observation) {
        if (observation == null) {
            return null;
        }
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation.plannerMessageContent(),
                observation.messageContent(),
                observation.summary()
        );
    }

    static String userVisibleContent(AgentRuntimeObservation observation) {
        if (observation == null) {
            return null;
        }
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation.messageContent(),
                observation.summary(),
                observation.plannerMessageContent()
        );
    }

    static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
