package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Запрос на импорт тест-кейсов из различных форматов.
 */
public record ImportTestCasesRequest(
        @NotNull(message = "ID проекта обязателен")
        UUID projectId,

        UUID sourceId,  // опционально - источник требований

        @NotBlank(message = "Формат данных обязателен")
        ImportFormat format,

        @NotBlank(message = "Содержимое для импорта обязательно")
        String content,

        ImportOptions options
) {
    /**
     * Поддерживаемые форматы импорта.
     */
    public enum ImportFormat {
        CSV,
        JSON,
        XML
    }

    /**
     * Опции импорта.
     */
    public record ImportOptions(
            boolean skipDuplicates,      // пропускать дубликаты по названию
            boolean updateExisting,      // обновлять существующие тест-кейсы
            TestCaseStatus defaultStatus,  // статус по умолчанию
            Priority defaultPriority       // приоритет по умолчанию
    ) {
        public ImportOptions {
            if (defaultStatus == null) defaultStatus = TestCaseStatus.DRAFT;
            if (defaultPriority == null) defaultPriority = Priority.MEDIUM;
        }
    }
}