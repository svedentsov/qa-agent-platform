package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для расширенного представления тест-кейса.
 */
public final class ExtendedTestCaseDto {

    private ExtendedTestCaseDto() {
    }

    /**
     * Расширенный ответ с данными тест-кейса.
     */
    public record ExtendedTestCaseResponse(
            UUID id,
            UUID projectId,
            String projectName,
            UUID sourceId,
            String title,
            String description,
            TestType type,
            Priority priority,
            TestCaseStatus status,
            String preconditions,
            List<TestCaseStep> steps,
            String expectedResult,
            Map<String, Object> testData,
            List<LabelDto.LabelResponse> labels,
            boolean automated,
            String automationStatus,
            String automationNotes,
            Integer estimatedDurationMinutes,
            String complexity,
            String owner,
            String reviewer,
            Long inputTokens,
            Long outputTokens,
            String createdBy,
            OffsetDateTime createdAt,
            String updatedBy,
            OffsetDateTime updatedAt,
            String approvedBy,
            OffsetDateTime approvedAt,
            OffsetDateTime lastExecutedAt,
            String lastExecutionStatus,
            int executionCount,
            boolean isFavorite,
            ExecutionMetricsSummary metrics,
            Map<String, Object> customFields
    ) {
    }

    /**
     * Сводка метрик выполнения.
     */
    public record ExecutionMetricsSummary(
            int totalExecutions,
            int passedCount,
            int failedCount,
            Double passRate,
            Double avgDurationSeconds,
            Double flakyScore,
            String stabilityTrend
    ) {
    }

    // ==================== Search ====================

    /**
     * Запрос на расширенный поиск.
     */
    public record AdvancedSearchRequest(
            String query,
            List<UUID> projectIds,
            List<TestCaseStatus> statuses,
            List<Priority> priorities,
            List<TestType> types,
            List<UUID> labelIds,
            String owner,
            String createdBy,
            OffsetDateTime createdFrom,
            OffsetDateTime createdTo,
            OffsetDateTime updatedFrom,
            OffsetDateTime updatedTo,
            Boolean automated,
            String automationStatus,
            Double minFlakyScore,
            Double maxFlakyScore,
            Boolean hasDefects,
            Boolean isFavorite,
            int page,
            int size,
            String sortBy,
            String sortDirection
    ) {
    }

    /**
     * Результат поиска с пагинацией.
     */
    public record SearchResultResponse(
            List<ExtendedTestCaseResponse> items,
            long totalElements,
            int totalPages,
            int currentPage,
            int pageSize,
            Map<String, Long> facets
    ) {
    }
}