package com.svedentsov.qa.tms.api.dto;

import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * DTO для запроса импорта тест-кейсов из внешних источников.
 */
public record ImportTestCasesRequest(
        @NotNull(message = "ID проекта должен быть указан")
        UUID projectId,

        UUID sourceId,  // Опциональное поле - источник данных

        @NotNull(message = "Формат импорта должен быть указан")
        ImportFormat format,

        @NotBlank(message = "Содержимое для импорта должно быть указано")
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
            boolean skipDuplicates,      // Пропускать дубликаты при загрузке
            boolean updateExisting,      // Обновлять существующие тест-кейсы
            TestCaseStatus defaultStatus,  // Статус по умолчанию
            Priority defaultPriority       // Приоритет по умолчанию
    ) {
        public ImportOptions {
            if (defaultStatus == null) defaultStatus = TestCaseStatus.DRAFT;
            if (defaultPriority == null) defaultPriority = Priority.MEDIUM;
        }
    }
}
