package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO классы для API объединения тест-кейсов.
 */
public final class MergeDtos {

    private MergeDtos() {
    }

    // ==================== Request DTOs ====================

    @Schema(description = "Запрос на предпросмотр объединения тест-кейсов")
    public record MergePreviewRequest(
            @Schema(description = "Список ID тест-кейсов для объединения", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotEmpty(message = "testCaseIds не может быть пустым")
            List<UUID> testCaseIds,

            @Schema(description = "ID проекта")
            UUID projectId,

            @Schema(description = "Настройки объединения")
            MergeOptions options
    ) {
        public MergePreviewRequest {
            if (options == null) {
                options = new MergeOptions(true, true, true, true, null, "User requested merge");
            }
        }
    }

    @Schema(description = "Запрос на выполнение объединения")
    public record MergeExecuteRequest(
            @Schema(description = "Список ID тест-кейсов для объединения", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotEmpty(message = "testCaseIds не может быть пустым")
            List<UUID> testCaseIds,

            @Schema(description = "ID проекта", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull UUID projectId,

            @Schema(description = "Настройки объединения")
            MergeOptions options,

            @Schema(description = "Утверждённый результат предпросмотра")
            ApprovedMergePreview approvedPreview
    ) {
        public MergeExecuteRequest {
            if (options == null) {
                options = new MergeOptions(true, true, true, true, null, "User requested merge");
            }
        }
    }

    @Schema(description = "Настройки объединения")
    public record MergeOptions(
            @Schema(description = "Сохранять историю изменений", defaultValue = "true")
            Boolean preserveHistory,

            @Schema(description = "Объединять комментарии", defaultValue = "true")
            Boolean mergeComments,

            @Schema(description = "Переносить связи с требованиями", defaultValue = "true")
            Boolean mergeTraceabilityLinks,

            @Schema(description = "Архивировать объединённые тест-кейсы", defaultValue = "true")
            Boolean archiveMerged,

            @Schema(description = "Кастомный заголовок для объединённого тест-кейса")
            String customTitle,

            @Schema(description = "Причина объединения")
            String mergeReason
    ) {
        public MergeOptions {
            if (preserveHistory == null) preserveHistory = true;
            if (mergeComments == null) mergeComments = true;
            if (mergeTraceabilityLinks == null) mergeTraceabilityLinks = true;
            if (archiveMerged == null) archiveMerged = true;
            if (mergeReason == null) mergeReason = "User requested merge";
        }
    }

    @Schema(description = "Утверждённый результат предпросмотра")
    public record ApprovedMergePreview(
            @Schema(description = "Утверждённый заголовок")
            String title,

            @Schema(description = "Утверждённое описание")
            String description,

            @Schema(description = "Утверждённые шаги")
            List<MergedStepDto> steps,

            @Schema(description = "Утверждённые предусловия")
            String preconditions,

            @Schema(description = "Утверждённый ожидаемый результат")
            String expectedResult,

            @Schema(description = "Утверждённый тип")
            TestType type,

            @Schema(description = "Утверждённый приоритет")
            Priority priority
    ) {
    }

    // ==================== Response DTOs ====================

    @Schema(description = "Результат предпросмотра объединения")
    public record MergePreviewResponse(
            @Schema(description = "Успешность операции")
            boolean success,

            @Schema(description = "Сообщение об ошибке")
            String error,

            @Schema(description = "Предложенный заголовок")
            String proposedTitle,

            @Schema(description = "Предложенное описание")
            String proposedDescription,

            @Schema(description = "Предложенный тип")
            TestType proposedType,

            @Schema(description = "Предложенный приоритет")
            Priority proposedPriority,

            @Schema(description = "Объединённые шаги")
            List<MergedStepDto> mergedSteps,

            @Schema(description = "Объединённые предусловия")
            String mergedPreconditions,

            @Schema(description = "Объединённый ожидаемый результат")
            String mergedExpectedResult,

            @Schema(description = "Объединённые тестовые данные")
            Map<String, Object> mergedTestData,

            @Schema(description = "Связи с требованиями")
            List<TraceabilityLinkInfo> combinedLinks,

            @Schema(description = "Комментарии")
            List<CommentInfo> combinedComments,

            @Schema(description = "Выявленные конфликты")
            List<MergeConflictDto> conflicts,

            @Schema(description = "Рекомендация по объединению")
            MergeRecommendationDto recommendation,

            @Schema(description = "Статистика исходных тест-кейсов")
            MergeSourceStatistics sourceStatistics
    ) {
        public static MergePreviewResponse error(String error) {
            return new MergePreviewResponse(false, error, null, null, null, null,
                    null, null, null, null, null, null, null, null, null);
        }
    }

    @Schema(description = "Результат выполнения объединения")
    public record MergeResultResponse(
            @Schema(description = "Успешность операции")
            boolean success,

            @Schema(description = "Сообщение об ошибке")
            String error,

            @Schema(description = "ID созданного объединённого тест-кейса")
            UUID mergedTestCaseId,

            @Schema(description = "Заголовок объединённого тест-кейса")
            String mergedTitle,

            @Schema(description = "ID архивированных тест-кейсов")
            List<UUID> archivedTestCaseIds,

            @Schema(description = "Количество перенесённых связей")
            int transferredLinksCount,

            @Schema(description = "Количество перенесённых комментариев")
            int transferredCommentsCount,

            @Schema(description = "ID записи об объединении")
            UUID mergeRecordId,

            @Schema(description = "Время выполнения (мс)")
            long durationMs
    ) {
        public static MergeResultResponse error(String error) {
            return new MergeResultResponse(false, error, null, null, null, 0, 0, null, 0);
        }
    }

    // ==================== Nested DTOs ====================

    @Schema(description = "Объединённый шаг")
    public record MergedStepDto(
            @Schema(description = "Порядковый номер")
            int order,

            @Schema(description = "Действие")
            String action,

            @Schema(description = "Тестовые данные для шага")
            String testData,

            @Schema(description = "Ожидаемый результат")
            String expectedResult,

            @Schema(description = "Исходные тест-кейсы, из которых пришёл шаг")
            List<String> sourceTestCases,

            @Schema(description = "Признак объединения из нескольких шагов")
            boolean isMerged,

            @Schema(description = "Примечание к объединению")
            String mergeNote
    ) {
    }

    @Schema(description = "Конфликт при объединении")
    public record MergeConflictDto(
            @Schema(description = "Поле с конфликтом")
            String field,

            @Schema(description = "Название поля для отображения")
            String fieldLabel,

            @Schema(description = "Разные значения")
            List<ConflictValueDto> values,

            @Schema(description = "Предлагаемое решение")
            String proposedResolution,

            @Schema(description = "Можно разрешить автоматически")
            boolean autoResolvable
    ) {
    }

    @Schema(description = "Значение в конфликте")
    public record ConflictValueDto(
            @Schema(description = "ID тест-кейса")
            UUID testCaseId,

            @Schema(description = "Название тест-кейса")
            String testCaseTitle,

            @Schema(description = "Значение")
            String value
    ) {
    }

    @Schema(description = "Рекомендация по объединению")
    public record MergeRecommendationDto(
            @Schema(description = "Рекомендуется ли объединение")
            boolean shouldMerge,

            @Schema(description = "Уверенность в рекомендации (0.0-1.0)")
            double confidence,

            @Schema(description = "Обоснование")
            String reasoning,

            @Schema(description = "Предупреждения")
            List<String> warnings
    ) {
    }

    @Schema(description = "Информация о связи с требованием")
    public record TraceabilityLinkInfo(
            @Schema(description = "ID связи")
            UUID linkId,

            @Schema(description = "ID целевой сущности")
            UUID targetEntityId,

            @Schema(description = "Тип целевой сущности")
            String targetEntityType,

            @Schema(description = "Название/заголовок целевой сущности")
            String targetTitle,

            @Schema(description = "Тип связи")
            String linkType,

            @Schema(description = "ID исходного тест-кейса")
            UUID sourceTestCaseId
    ) {
    }

    @Schema(description = "Информация о комментарии")
    public record CommentInfo(
            @Schema(description = "ID комментария")
            UUID commentId,

            @Schema(description = "Содержимое")
            String content,

            @Schema(description = "Тип комментария")
            String commentType,

            @Schema(description = "Автор")
            String author,

            @Schema(description = "Дата создания")
            OffsetDateTime createdAt,

            @Schema(description = "ID исходного тест-кейса")
            UUID sourceTestCaseId,

            @Schema(description = "Название исходного тест-кейса")
            String sourceTestCaseTitle
    ) {
    }

    @Schema(description = "Статистика исходных тест-кейсов")
    public record MergeSourceStatistics(
            @Schema(description = "Количество тест-кейсов")
            int count,

            @Schema(description = "Общее количество шагов")
            int totalSteps,

            @Schema(description = "Количество уникальных шагов после объединения")
            int mergedSteps,

            @Schema(description = "Количество связей с требованиями")
            int totalLinks,

            @Schema(description = "Количество комментариев")
            int totalComments,

            @Schema(description = "Список исходных тест-кейсов")
            List<SourceTestCaseInfo> testCases
    ) {
    }

    @Schema(description = "Информация об исходном тест-кейсе")
    public record SourceTestCaseInfo(
            @Schema(description = "ID тест-кейса")
            UUID id,

            @Schema(description = "Заголовок")
            String title,

            @Schema(description = "Тип")
            TestType type,

            @Schema(description = "Приоритет")
            Priority priority,

            @Schema(description = "Описание")
            String description,

            @Schema(description = "Предусловия")
            String preconditions,

            @Schema(description = "Ожидаемый результат")
            String expectedResult,

            @Schema(description = "Шаги тест-кейса")
            List<SourceStepDto> steps,

            @Schema(description = "Тестовые данные")
            String testData,

            @Schema(description = "Количество шагов")
            int stepsCount,

            @Schema(description = "Количество связей")
            int linksCount,

            @Schema(description = "Количество комментариев")
            int commentsCount
    ) {
    }

    @Schema(description = "Шаг исходного тест-кейса")
    public record SourceStepDto(
            @Schema(description = "Порядковый номер")
            int order,

            @Schema(description = "Действие")
            String action,

            @Schema(description = "Ожидаемый результат")
            String expectedResult
    ) {
    }

    // ==================== History DTOs ====================

    @Schema(description = "Запись истории объединений")
    public record MergeHistoryRecord(
            @Schema(description = "ID записи")
            UUID id,

            @Schema(description = "ID проекта")
            UUID projectId,

            @Schema(description = "ID созданного тест-кейса")
            UUID mergedTestCaseId,

            @Schema(description = "Заголовок созданного тест-кейса")
            String mergedTestCaseTitle,

            @Schema(description = "ID исходных тест-кейсов")
            List<UUID> sourceTestCaseIds,

            @Schema(description = "Заголовки исходных тест-кейсов")
            List<String> sourceTestCaseTitles,

            @Schema(description = "Причина объединения")
            String mergeReason,

            @Schema(description = "Кто выполнил объединение")
            String mergedBy,

            @Schema(description = "Время объединения")
            OffsetDateTime mergedAt,

            @Schema(description = "Можно ли откатить")
            boolean canRollback
    ) {
    }
}