package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record TrendsDriftDashboardResponse(
        HeaderMetaDto headerMeta,
        FilterStateDto filters,
        List<KpiDto> kpis,
        List<MetricTrendDto> metricTrends,
        DriftHeatmapDto driftHeatmap,
        List<RegressionAnomalyRowDto> regressions,
        SelectedDriftDto selectedDrift,
        DataQualityDto dataQuality,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            UUID projectId,
            UUID modelVersionId,
            Instant periodStart,
            Instant periodEnd,
            Instant compareStart,
            Instant compareEnd,
            Instant currentBucketStart,
            Instant currentBucketEnd,
            Instant baselineWindowStart,
            Instant baselineWindowEnd,
            boolean baselineFound,
            String dataFreshness,
            String dataQualityStatus,
            List<String> dataQualityWarnings,
            String selectedMetricCode,
            String selectedAgentName
    ) {
    }

    @Builder
    public record FilterStateDto(
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            String agentName,
            String agentLevel,
            List<String> metricCodes,
            String severity,
            String status,
            String groupBy,
            String interval,
            String selectedMetricCode,
            String selectedAgentName,
            List<String> availableMetricCodes,
            List<String> availableAgentNames,
            List<String> availableAgentLevels,
            List<String> availableSeverities,
            List<String> availableStatuses
    ) {
    }

    @Builder
    public record KpiDto(
            String key,
            String title,
            BigDecimal value,
            String formattedValue,
            String unit,
            BigDecimal delta,
            String formattedDelta,
            String deltaUnit,
            String deltaDirection,
            String severity,
            String sourceMetricCode,
            String sourceType,
            Integer currentSampleCount,
            Integer baselineSampleCount,
            BigDecimal currentStdDev,
            BigDecimal baselineStdDev,
            String severityReason,
            String periodLabel,
            String comparePeriodLabel
    ) {
    }

    @Builder
    public record MetricTrendDto(
            String metricCode,
            String metricName,
            String unit,
            String direction,
            List<TrendPointDto> points
    ) {
    }

    @Builder
    public record TrendPointDto(
            OffsetDateTime timestamp,
            BigDecimal value,
            String formattedValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            String severity,
            Integer sampleCount,
            BigDecimal delta,
            String formattedDelta,
            String deltaDirection
    ) {
    }

    @Builder
    public record DriftHeatmapDto(
            List<String> metricCodes,
            List<String> metricNames,
            List<MetricGroupHeaderDto> metricGroups,
            List<DriftHeatmapRowDto> rows,
            BigDecimal minZScore,
            BigDecimal maxZScore
    ) {
    }

    @Builder
    public record MetricGroupHeaderDto(
            String groupCode,
            String groupName,
            int startIndex,
            int span,
            List<String> metricCodes
    ) {
    }

    @Builder
    public record DriftHeatmapRowDto(
            String agentName,
            String agentLevel,
            String maxSeverity,
            List<DriftHeatmapCellDto> cells
    ) {
    }

    @Builder
    public record DriftHeatmapCellDto(
            String agentName,
            String agentLevel,
            String metricCode,
            String metricName,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal relativeDeltaPercent,
            BigDecimal zScore,
            BigDecimal driftScore,
            String severity,
            String status,
            String direction,
            String unit,
            String groupCode,
            String groupName,
            String sourceType,
            OffsetDateTime lastSeenAt,
            Integer currentSampleCount,
            Integer baselineSampleCount,
            BigDecimal currentStdDev,
            BigDecimal baselineStdDev,
            String severityReason,
            String thresholdContext,
            String tooltip
    ) {
    }

    @Builder
    public record RegressionAnomalyRowDto(
            String anomalyId,
            OffsetDateTime detectedAt,
            String agentName,
            String agentLevel,
            String metricCode,
            String metricName,
            String severity,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal zScore,
            String duration,
            String status,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            String unit,
            String direction,
            long linkedRunCount,
            String anomalyType,
            List<UUID> relatedRunIds,
            Map<String, String> drillDownParams,
            String detectionModel,
            BigDecimal confidenceDeltaPct,
            String confidenceLabel,
            String baselineWindowLabel,
            String currentWindowLabel,
            String severityReason
    ) {
    }

    @Builder
    public record SelectedDriftDto(
            String title,
            String metricCode,
            String metricName,
            String agentName,
            String severity,
            String status,
            String explanation,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal relativeDeltaPercent,
            BigDecimal zScore,
            Instant periodStart,
            Instant periodEnd,
            Instant compareStart,
            Instant compareEnd,
            List<AffectedAgentDto> affectedAgents,
            List<VerdictChangeDto> verdictChanges,
            List<VerdictDistributionDto> verdictDistribution,
            AlertStatusDto alertStatus,
            List<RecommendedActionDto> recommendedActions,
            Map<String, String> drillDownParams,
            String currentWindowLabel,
            String baselineWindowLabel,
            String comparePeriodLabel,
            String severityReason,
            String detectionModel,
            BigDecimal confidenceDeltaPct,
            List<RelatedLinkDto> relatedLinks,
            List<RecentChangeDto> recentChanges
    ) {
    }

    @Builder
    public record RelatedLinkDto(
            String code,
            String title,
            String type,
            String path
    ) {
    }

    @Builder
    public record RecentChangeDto(
            String entityType,
            String entityName,
            String action,
            String actor,
            OffsetDateTime changedAt,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record AffectedAgentDto(
            String agentName,
            String agentLevel,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            String severity
    ) {
    }

    @Builder
    public record VerdictChangeDto(
            String agentName,
            String agentLevel,
            String fromVerdict,
            String toVerdict,
            BigDecimal currentScore,
            BigDecimal baselineScore
    ) {
    }

    @Builder
    public record VerdictDistributionDto(
            String category,
            String label,
            long currentCount,
            long baselineCount,
            BigDecimal currentPercent,
            BigDecimal baselinePercent,
            BigDecimal deltaPercent,
            String formattedCurrentPercent,
            String formattedBaselinePercent,
            String formattedDeltaPercent
    ) {
    }

    @Builder
    public record AlertStatusDto(
            String sourceAlertId,
            String level,
            OffsetDateTime createdAt,
            OffsetDateTime openedAt,
            OffsetDateTime lastTriggeredAt,
            String frequency,
            String channel,
            List<String> channels,
            String status
    ) {
    }

    @Builder
    public record RecommendedActionDto(
            String code,
            String title,
            String description,
            String priority,
            String status,
            String actionType,
            String sourceAnomalyId,
            String metricCode,
            String agentName,
            Map<String, Object> expectedImpact,
            Map<String, String> linkParams
    ) {
    }

    @Builder
    public record DataQualityDto(
            String status,
            long currentSampleCount,
            long baselineSampleCount,
            boolean baselineFound,
            List<String> warnings,
            List<String> notes
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int returned,
            int total,
            boolean hasMore
    ) {
    }
}
