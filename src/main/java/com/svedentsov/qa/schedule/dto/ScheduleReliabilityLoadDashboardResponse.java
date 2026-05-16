package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleReliabilityLoadDashboardResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowEnd,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant generatedAt,
        List<DashboardKpi> kpis,
        List<RunsOverTimePoint> runsOverTime,
        List<DurationTrendPoint> durationTrend,
        List<RetryDistributionBucket> retryDistribution,
        List<LoadForecastPoint> loadForecast,
        List<UnstableSchedule> unstableSchedules,
        List<HandlerBottleneck> handlerBottlenecks,
        List<ScheduleConflict> scheduleConflicts,
        List<OptimizationRecommendation> recommendations,
        List<ScheduleRow> scheduleRows
) {
    public record DashboardKpi(
            String id,
            String title,
            Double value,
            String unit,
            Double delta,
            String direction,
            String severity,
            String dataQuality,
            String hint,
            Double thresholdWarning,
            Double thresholdCritical
    ) {}

    public record RunsOverTimePoint(
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant bucketStart,
            long successfulRuns,
            long failedRuns,
            long missedRuns
    ) {}

    public record DurationTrendPoint(
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant bucketStart,
            Double averageDurationMs,
            Double p95DurationMs
    ) {}

    public record RetryDistributionBucket(
            String label,
            long runs,
            Double percent
    ) {}

    public record LoadForecastPoint(
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant bucketStart,
            Long actualRuns,
            Long forecastRuns
    ) {}

    public record UnstableSchedule(
            Long scheduledJobId,
            String name,
            String handlerClass,
            Double reliability,
            long failedRuns,
            long totalRuns,
            Double p95DurationMs
    ) {}

    public record HandlerBottleneck(
            String handlerClass,
            Double utilization,
            long totalRuns,
            long failedRuns,
            Double p95DurationMs,
            long activeRuns,
            boolean estimated
    ) {}

    public record ScheduleConflict(
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant conflictAt,
            String handlerClass,
            List<Long> scheduledJobIds,
            List<String> scheduleNames,
            String reason,
            Double estimatedLoad,
            List<String> resourceCodes,
            String conflictType,
            String recommendation
    ) {}

    public record OptimizationRecommendation(
            String id,
            String severity,
            String title,
            String description,
            String evidence,
            String targetType,
            String targetId,
            String suggestedAction,
            String impact,
            String effort,
            List<Long> relatedScheduleIds
    ) {}

    public record ScheduleRow(
            Long scheduledJobId,
            String name,
            String handlerClass,
            String status,
            boolean enabled,
            Double reliability,
            long failedRuns,
            long totalRuns,
            Double averageDurationMs,
            Double p95DurationMs,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant nextExecutionAt,
            List<Double> trend,
            String lastFailureType,
            String lastError,
            String ownerTeam,
            String retryState,
            Long timeoutMs,
            Double cost,
            Double costPerSuccessfulRun
    ) {}
}
