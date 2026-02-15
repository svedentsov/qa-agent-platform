package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * Запрос на синхронизацию тест-кейсов с Jira.
 */
public record JiraSyncRequest(
        @NotNull(message = "ID проекта обязателен")
        UUID projectId,

        @NotBlank(message = "Ключ проекта Jira обязателен")
        String jiraProjectKey,

        List<UUID> testCaseIds,  // если null - синхронизировать все тест-кейсы проекта

        SyncDirection direction,

        SyncOptions options
) {
    public JiraSyncRequest {
        if (direction == null) {
            direction = SyncDirection.PUSH;
        }
        if (options == null) {
            options = new SyncOptions(false, true, false);
        }
    }

    /**
     * Направление синхронизации.
     */
    public enum SyncDirection {
        PUSH,  // Отправить в Jira
        PULL,  // Забрать из Jira
        BIDIRECTIONAL  // Двусторонняя синхронизация
    }

    /**
     * Опции синхронизации.
     */
    public record SyncOptions(
            boolean overwriteExisting,  // Перезаписывать существующие
            boolean createNew,          // Создавать новые
            boolean deleteOrphaned      // Удалять неактуальные
    ) {}
}
