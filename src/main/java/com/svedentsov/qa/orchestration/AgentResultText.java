package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentResult;

/**
 * Единые пользовательские формулировки для результата агента.
 */
public final class AgentResultText {

    private AgentResultText() {
    }

    public static String summaryOrStatus(AgentResult result) {
        if (result == null) {
            return "Агент не вернул результат.";
        }
        if (hasText(result.summary())) {
            return result.summary();
        }
        return "Статус: " + statusLabel(result.status());
    }

    public static String statusLabel(AgentResult.Status status) {
        if (status == null) {
            return "неизвестен";
        }
        return switch (status) {
            case SUCCESS -> "успешно";
            case FAILURE -> "ошибка";
            case PENDING -> "ожидает подтверждения";
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
