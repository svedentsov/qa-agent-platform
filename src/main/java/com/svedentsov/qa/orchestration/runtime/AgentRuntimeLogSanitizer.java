package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

/**
 * Формирует безопасные для логов описания ошибок агентской среды без сырого пользовательского ввода.
 */
public final class AgentRuntimeLogSanitizer {

    private AgentRuntimeLogSanitizer() {
    }

    public static String errorSummary(Throwable error) {
        if (error == null) {
            return "неизвестная ошибка";
        }
        String type = error.getClass().getSimpleName();
        String message = AgentRuntimeRedactor.redactText(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(error.getMessage())
        );
        return message.isBlank() ? type : type + ": " + message;
    }
}
