package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeTaskTextArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

/**
 * Нормализует текст и подзадачу для возврата результата фонового дочернего запуска в чат.
 */
record AgentBackgroundChildResultReentryPayload(
        AgentRuntimeDecision decision,
        AgentRuntimeObservation observation
) {

    static AgentBackgroundChildResultReentryPayload from(
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation
    ) {
        return new AgentBackgroundChildResultReentryPayload(decision, observation);
    }

    String content() {
        if (observation == null) {
            return "";
        }
        String summary = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation.summary(),
                observation.messageContent(),
                observation.plannerMessageContent()
        );
        return switch (observation.status()) {
            case SUCCESS -> "Результат фоновой дочерней задачи: " + summary;
            case PENDING_APPROVAL -> "Фоновая дочерняя задача ожидает подтверждения: " + summary;
            case UNSUPPORTED -> "Фоновая дочерняя задача не поддержана: " + summary;
            case FAILURE -> "Фоновая дочерняя задача завершилась ошибкой: " + summary;
        };
    }

    String subtask() {
        return AgentRuntimeTaskTextArguments.from(decision)
                .subtaskTaskOrQuery(null, "Фоновая делегированная дочерняя задача.");
    }
}
