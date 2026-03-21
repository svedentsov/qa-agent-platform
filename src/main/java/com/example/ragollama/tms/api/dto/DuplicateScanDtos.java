package com.example.ragollama.tms.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.example.ragollama.tms.domain.testcase.model.SimilarTestCase.SimilarityCategory;

/**
 * DTO классы для API поиска дубликатов тест-кейсов.
 */
public final class DuplicateScanDtos {

    private DuplicateScanDtos() {
    }

    // ==================== Request DTOs ====================

    @Schema(description = "Запрос на сканирование тест-кейсов на дубликаты")
    public record DuplicateScanRequest(
            @Schema(description = "Список ID тест-кейсов для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotEmpty(message = "testCaseIds не может быть пустым")
            List<UUID> testCaseIds,

            @Schema(description = "ID проекта")
            UUID projectId,

            @Schema(description = "Порог схожести (0.1-1.0)", defaultValue = "0.7")
            @DecimalMin(value = "0.1", message = "Минимальный порог схожести: 0.1")
            @DecimalMax(value = "1.0", message = "Максимальный порог схожести: 1.0")
            Double similarityThreshold,

            @Schema(description = "Генерировать предложения действий", defaultValue = "true")
            Boolean includeActions,

            @Schema(description = "Автоматически применять действия", defaultValue = "false")
            Boolean autoApply
    ) {
        public DuplicateScanRequest {
            if (similarityThreshold == null) {
                similarityThreshold = 0.7;
            }
            if (includeActions == null) {
                includeActions = true;
            }
            if (autoApply == null) {
                autoApply = false;
            }
        }
    }

    @Schema(description = "Запрос на применение действия к паре дубликатов")
    public record ApplyActionRequest(
            @Schema(description = "ID основного тест-кейса", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull UUID primaryTestCaseId,

            @Schema(description = "ID тест-кейса-дубликата", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull UUID duplicateTestCaseId,

            @Schema(description = "Действие", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull ActionType action,

            @Schema(description = "Причина действия")
            String reason,

            @Schema(description = "ID сессии сканирования")
            UUID sessionId
    ) {
    }

    // ==================== Response DTOs ====================

    @Schema(description = "Результат сканирования на дубликаты")
    public record DuplicateScanResult(
            @Schema(description = "ID сессии сканирования")
            UUID scanId,

            @Schema(description = "Количество просканированных тест-кейсов")
            int totalScanned,

            @Schema(description = "Количество найденных пар дубликатов")
            int duplicatePairsFound,

            @Schema(description = "Список пар дубликатов")
            List<DuplicatePair> pairs,

            @Schema(description = "Распределение по категориям схожести")
            Map<String, Long> byCategory,

            @Schema(description = "Краткое резюме")
            String summary,

            @Schema(description = "Время сканирования (мс)")
            long durationMs
    ) {
    }

    @Schema(description = "Пара дубликатов")
    public record DuplicatePair(
            @Schema(description = "ID первого тест-кейса")
            UUID testCaseAId,

            @Schema(description = "Название первого тест-кейса")
            String testCaseATitle,

            @Schema(description = "ID второго тест-кейса")
            UUID testCaseBId,

            @Schema(description = "Название второго тест-кейса")
            String testCaseBTitle,

            @Schema(description = "Оценка схожести (0.0-1.0)", example = "0.85")
            double similarityScore,

            @Schema(description = "Категория схожести")
            SimilarityCategory category,

            @Schema(description = "Причины схожести")
            List<String> matchReasons,

            @Schema(description = "Ключевые различия")
            List<String> differences,

            @Schema(description = "Рекомендуемое действие")
            RecommendedAction recommendedAction
    ) {
    }

    @Schema(description = "Рекомендуемое действие")
    public record RecommendedAction(
            @Schema(description = "Тип действия")
            ActionType action,

            @Schema(description = "ID целевого тест-кейса (для MERGE)")
            UUID targetTestCaseId,

            @Schema(description = "Обоснование")
            String reason,

            @Schema(description = "Уверенность в рекомендации (0.0-1.0)")
            double confidence
    ) {
    }

    @Schema(description = "Результат применения действия")
    public record ActionResult(
            @Schema(description = "Успешность операции")
            boolean success,

            @Schema(description = "Сообщение")
            String message,

            @Schema(description = "ID затронутых тест-кейсов")
            List<UUID> affectedTestCaseIds,

            @Schema(description = "Тип выполненного действия")
            ActionType actionType
    ) {
    }

    @Schema(description = "Сессия сканирования")
    public record ScanSession(
            @Schema(description = "ID сессии")
            UUID id,

            @Schema(description = "ID проекта")
            UUID projectId,

            @Schema(description = "Статус сессии")
            ScanStatus status,

            @Schema(description = "Количество просканированных тест-кейсов")
            int totalScanned,

            @Schema(description = "Количество найденных дубликатов")
            int duplicatesFound,

            @Schema(description = "Время начала")
            OffsetDateTime startedAt,

            @Schema(description = "Время завершения")
            OffsetDateTime completedAt,

            @Schema(description = "Порог схожести")
            double similarityThreshold,

            @Schema(description = "Результаты")
            List<DuplicatePair> results
    ) {
    }

    @Schema(description = "Событие прогресса сканирования")
    public record ScanProgressEvent(
            @Schema(description = "ID сессии")
            UUID sessionId,

            @Schema(description = "Текущий этап")
            ScanStage stage,

            @Schema(description = "Прогресс (0-100)")
            int progress,

            @Schema(description = "Сообщение")
            String message,

            @Schema(description = "Текущий обрабатываемый тест-кейс")
            CurrentTestCase currentTestCase,

            @Schema(description = "Найденные пары на текущий момент")
            List<DuplicatePair> foundPairs
    ) {
        public enum ScanStage {
            INITIALIZING,
            LOADING_TEST_CASES,
            CALCULATING_SIMILARITY,
            ANALYZING_PAIRS,
            GENERATING_RECOMMENDATIONS,
            SAVING_RESULTS,
            COMPLETED,
            FAILED
        }

        public record CurrentTestCase(
                UUID id,
                String title,
                int index,
                int total
        ) {
        }
    }

    // ==================== Enums ====================

    @Schema(description = "Тип действия над дубликатом")
    public enum ActionType {
        @Schema(description = "Объединить в один тест-кейс")
        MERGE,

        @Schema(description = "Пометить как устаревший")
        DEPRECATE,

        @Schema(description = "Оставить оба (разные сценарии)")
        KEEP_BOTH,

        @Schema(description = "Связать как связанные тесты")
        LINK_AS_RELATED,

        @Schema(description = "Требует ручного анализа")
        NEEDS_REVIEW
    }

    @Schema(description = "Статус сессии сканирования")
    public enum ScanStatus {
        PENDING,
        IN_PROGRESS,
        COMPLETED,
        FAILED,
        CANCELLED
    }
}