package com.example.ragollama.tms.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ответ на запрос синхронизации с Jira.
 */
public record JiraSyncResponse(
        boolean success,
        String message,
        Instant syncTime,
        SyncStatistics statistics,
        List<SyncDetail> details,
        List<SyncError> errors
) {
    /**
     * Статистика синхронизации.
     */
    public record SyncStatistics(
            int totalProcessed,
            int created,
            int updated,
            int skipped,
            int failed
    ) {
    }

    /**
     * Детали синхронизации конкретного тест-кейса.
     */
    public record SyncDetail(
            UUID testCaseId,
            String testCaseTitle,
            String jiraIssueKey,
            SyncAction action,
            String status
    ) {
    }

    /**
     * Действие при синхронизации.
     */
    public enum SyncAction {
        CREATED,    // Создан в Jira
        UPDATED,    // Обновлен в Jira
        IMPORTED,   // Импортирован из Jira
        SKIPPED,    // Пропущен
        FAILED      // Ошибка
    }

    /**
     * Ошибка синхронизации.
     */
    public record SyncError(
            UUID testCaseId,
            String testCaseTitle,
            String errorMessage
    ) {
    }

    /**
     * Создает успешный ответ.
     */
    public static JiraSyncResponse success(SyncStatistics stats, List<SyncDetail> details) {
        return new JiraSyncResponse(
                true,
                "Синхронизация успешно завершена",
                Instant.now(),
                stats,
                details,
                List.of()
        );
    }

    /**
     * Создает ответ с ошибками.
     */
    public static JiraSyncResponse partial(SyncStatistics stats, List<SyncDetail> details, List<SyncError> errors) {
        return new JiraSyncResponse(
                errors.isEmpty(),
                errors.isEmpty() ? "Синхронизация завершена" : "Синхронизация завершена с ошибками",
                Instant.now(),
                stats,
                details,
                errors
        );
    }

    /**
     * Создает ответ при полном провале.
     */
    public static JiraSyncResponse failed(String message, List<SyncError> errors) {
        return new JiraSyncResponse(
                false,
                message,
                Instant.now(),
                new SyncStatistics(0, 0, 0, 0, errors.size()),
                List.of(),
                errors
        );
    }
}
