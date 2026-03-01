package com.example.ragollama.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTO для аналитики и статистики тест-кейсов.
 */
public final class AnalyticsDto {

    private AnalyticsDto() {
    }

    // ==================== Project Analytics ====================

    /**
     * Аналитика проекта.
     */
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

    /**
     * Данные для дашборда.
     */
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
}