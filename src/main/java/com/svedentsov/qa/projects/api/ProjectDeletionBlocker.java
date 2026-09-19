package com.svedentsov.qa.projects.api;

import java.util.Locale;

/** Safe deletion blocker contract; labels never expose physical table names. */
public record ProjectDeletionBlocker(
        String code,
        String label,
        Long count
) {

    public ProjectDeletionBlocker {
        code = normalizeCode(code);
        label = label == null || label.isBlank() ? labelFor(code) : label.trim();
    }

    public static ProjectDeletionBlocker of(String code, Long count) {
        return new ProjectDeletionBlocker(code, labelFor(code), count);
    }

    public static String labelFor(String code) {
        String normalized = normalizeCode(code);
        return switch (normalized) {
            case "TESTING" -> "Тестирование";
            case "ISSUES" -> "Задачи";
            case "PUSH_QUALITY" -> "Качество push";
            case "AUDIT" -> "Аудит";
            case "USAGE_UNAVAILABLE" -> "Данные использования недоступны";
            case "SAFE_DELETE_UNAVAILABLE" -> "Удаление недоступно";
            default -> "Связанные данные";
        };
    }

    private static String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            return "UNKNOWN";
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
