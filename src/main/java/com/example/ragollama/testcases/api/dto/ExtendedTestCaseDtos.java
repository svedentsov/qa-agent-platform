package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCaseBulkOperation;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для расширенного функционала тест-кейсов.
 */
public final class ExtendedTestCaseDtos {

    private ExtendedTestCaseDtos() {
    }

    // ==================== Favorites ====================

    public record FavoriteResponse(
            UUID id,
            UUID testCaseId,
            String testCaseTitle,
            String userId,
            OffsetDateTime createdAt
    ) {
    }

    // ==================== Saved Filters ====================

    public record SavedFilterRequest(
            UUID projectId,
            String name,
            String description,
            Map<String, Object> filterConfig,
            boolean isPublic
    ) {
    }

    public record SavedFilterResponse(
            UUID id,
            UUID projectId,
            String userId,
            String name,
            String description,
            Map<String, Object> filterConfig,
            boolean isPublic,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    // ==================== Labels ====================

    public record LabelRequest(
            String name,
            String color,
            String icon,
            String description,
            int priority
    ) {
    }

    public record LabelResponse(
            UUID id,
            UUID projectId,
            String name,
            String color,
            String icon,
            String description,
            int priority,
            String createdBy,
            OffsetDateTime createdAt
    ) {
    }

    // ==================== Bulk Operations ====================

    public record BulkOperationRequest(
            TestCaseBulkOperation.OperationType operationType,
            List<UUID> targetIds,
            Map<String, Object> operationConfig
    ) {
    }

    public record BulkOperationResponse(
            UUID id,
            UUID projectId,
            String userId,
            TestCaseBulkOperation.OperationType operationType,
            int totalCount,
            int processedCount,
            int successCount,
            int errorCount,
            TestCaseBulkOperation.Status status,
            List<BulkOperationError> errors,
            OffsetDateTime createdAt,
            OffsetDateTime completedAt
    ) {
    }

    public record BulkOperationError(
            UUID testCaseId,
            String error
    ) {
    }

    // ==================== Extended Test Case ====================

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
            List<LabelResponse> labels,
            boolean automated,
            String automationStatus,
            String automationNotes,
            Integer estimatedDurationMinutes,
            String complexity,
            String owner,
            String reviewer,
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

    // ==================== Analytics ====================

    public record ProjectAnalyticsResponse(
            UUID projectId,
            String projectName,
            int totalTestCases,
            int activeTestCases,
            int draftTestCases,
            int archivedTestCases,
            int automatedTestCases,
            int totalRuns,
            int activeRuns,
            int totalSuites,
            int totalDefects,
            int openDefects,
            double avgPassRate,
            Double avgExecutionTimeSeconds,
            double coveragePercentage,
            int flakyTestsCount,
            int staleTestsCount,
            OffsetDateTime lastRunAt,
            List<StatusDistribution> statusDistribution,
            List<PriorityDistribution> priorityDistribution,
            List<TypeDistribution> typeDistribution
    ) {
    }

    public record StatusDistribution(String status, int count) {
    }

    public record PriorityDistribution(String priority, int count) {
    }

    public record TypeDistribution(String type, int count) {
    }

    // ==================== Dashboard ====================

    public record DashboardResponse(
            SummaryStats summary,
            List<RecentActivity> recentActivities,
            List<TrendPoint> passRateTrend,
            List<FlakyTestCase> flakyTestCases,
            List<StaleTestCase> staleTestCases,
            List<UpcomingSchedule> upcomingSchedules
    ) {
    }

    public record SummaryStats(
            int totalTestCases,
            int activeRuns,
            int pendingApprovals,
            int activeDefects,
            double avgPassRate,
            int automatedCount,
            double automationPercentage
    ) {
    }

    public record RecentActivity(
            String type,
            UUID entityId,
            String entityTitle,
            String action,
            String user,
            OffsetDateTime timestamp
    ) {
    }

    public record TrendPoint(
            String date,
            double value
    ) {
    }

    public record FlakyTestCase(
            UUID id,
            String title,
            double flakyScore,
            int totalExecutions,
            Double passRate
    ) {
    }

    public record StaleTestCase(
            UUID id,
            String title,
            OffsetDateTime lastExecutedAt,
            int daysSinceExecution
    ) {
    }

    public record UpcomingSchedule(
            UUID id,
            String name,
            OffsetDateTime scheduledAt,
            String scheduleType
    ) {
    }

    // ==================== Export/Import ====================

    public record ExportRequest(
            ExportType exportType,
            List<UUID> testCaseIds,
            Map<String, Object> filterConfig,
            boolean includeHistory,
            boolean includeMetrics
    ) {
    }

    public record ExportResponse(
            UUID exportId,
            ExportType exportType,
            int totalCount,
            String status,
            String downloadUrl,
            OffsetDateTime createdAt
    ) {
    }

    public record ImportRequest(
            ImportType importType,
            String fileName,
            String fileContent,
            boolean skipDuplicates,
            boolean updateExisting
    ) {
    }

    public record ImportResponse(
            UUID importId,
            ImportType importType,
            int totalCount,
            int importedCount,
            int skippedCount,
            int errorCount,
            String status,
            List<ImportError> errors,
            OffsetDateTime createdAt
    ) {
    }

    public record ImportError(
            int row,
            String field,
            String error
    ) {
    }

    public enum ExportType {
        EXCEL, CSV, JSON, XML, PDF
    }

    public enum ImportType {
        EXCEL, CSV, JSON, XML
    }

    // ==================== Clone ====================

    public record CloneRequest(
            UUID sourceTestCaseId,
            String newTitle,
            boolean copyLabels,
            boolean copyAttachments
    ) {
    }

    public record CloneResponse(
            UUID originalId,
            UUID clonedId,
            String clonedTitle
    ) {
    }

    // ==================== Quick Edit ====================

    public record QuickEditRequest(
            UUID testCaseId,
            String field,
            Object newValue
    ) {
    }

    public record QuickEditResponse(
            UUID testCaseId,
            String field,
            Object oldValue,
            Object newValue,
            OffsetDateTime updatedAt
    ) {
    }

    // ==================== Search ====================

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