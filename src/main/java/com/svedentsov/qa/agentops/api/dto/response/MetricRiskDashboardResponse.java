package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record MetricRiskDashboardResponse(
        HeaderMetaDto headerMeta,
        MetricSummaryDto summary,
        MetricThresholdsDto thresholds,
        ThresholdProfileDto thresholdProfile,
        MetricOwnerDto owner,
        String status,
        HardGateDto hardGate,
        List<TrendPointDto> trend,
        DistributionDto distribution,
        List<BreakdownRowDto> agentBreakdown,
        List<BreakdownRowDto> modelBreakdown,
        List<BreakdownRowDto> scenarioPackageBreakdown,
        List<BaselineComparisonRowDto> baselineComparison,
        List<LatestRunDto> latestRuns,
        List<VersionComparisonDto> versionComparison,
        MetricDetailsDto metricDetails,
        List<SourceSignalDto> sourceSignals,
        DataQualityDto dataQuality,
        List<String> affectedProfiles,
        ScoreContributionDto scoreContribution,
        List<RelatedMetricDto> relatedMetrics,
        List<MetricAnomalyDto> anomalies,
        TokenCorrelationDto tokenCorrelation,
        AnalysisPanelDto analysisPanel,
        List<RecommendedActionDto> recommendedActions,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            Instant periodStart,
            Instant periodEnd,
            Instant compareStart,
            Instant compareEnd,
            boolean baselineFound,
            String dataFreshness,
            String granularity
    ) {
    }

    @Builder
    public record MetricSummaryDto(
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal currentValue,
            String formattedValue,
            BigDecimal baselineValue,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal deltaPercent,
            String formattedDeltaPercent,
            String deltaDirection,
            String status,
            List<String> statusReasons
    ) {
    }

    @Builder
    public record MetricThresholdsDto(
            BigDecimal target,
            BigDecimal warning,
            BigDecimal critical,
            String formattedTarget,
            String formattedWarning,
            String formattedCritical,
            String unit,
            String direction
    ) {
    }

    @Builder
    public record MetricOwnerDto(
            String name,
            String email,
            String raw
    ) {
    }

    @Builder
    public record HardGateDto(
            boolean enabled,
            boolean evaluated,
            boolean passed,
            BigDecimal failThreshold,
            String formattedFailThreshold,
            String reason
    ) {
    }

    @Builder
    public record TrendPointDto(
            OffsetDateTime timestamp,
            BigDecimal value,
            String formattedValue,
            BigDecimal movingAverageValue,
            String formattedMovingAverageValue,
            String status,
            long sampleCount,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record DistributionDto(
            List<DistributionBucketDto> buckets,
            BigDecimal target,
            BigDecimal warning,
            BigDecimal critical
    ) {
    }

    @Builder
    public record DistributionBucketDto(
            String code,
            String label,
            BigDecimal minInclusive,
            BigDecimal maxExclusive,
            long count,
            BigDecimal percent,
            String status,
            long criticalRunCount,
            BigDecimal criticalRunPercent,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record BreakdownRowDto(
            String entityType,
            String code,
            String name,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal deltaPercent,
            String formattedDeltaPercent,
            String deltaDirection,
            String status,
            long runCount,
            BigDecimal runSharePercent,
            String formattedRunSharePercent,
            Long totalTokens,
            BigDecimal tokenSharePercent,
            String formattedTokenSharePercent,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record BaselineComparisonRowDto(
            String metricCode,
            String metricName,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            String deltaDirection,
            String status,
            String unit
    ) {
    }

    @Builder
    public record LatestRunDto(
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime startedAt,
            OffsetDateTime calculatedAt,
            String agentName,
            String agentLevel,
            String modelName,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            String scenarioPackageCode,
            String scenarioPackageName,
            String scenarioName,
            BigDecimal metricValue,
            String formattedMetricValue,
            String status,
            String verdict,
            List<String> tags,
            String comment,
            String inspectorPath
    ) {
    }

    @Builder
    public record VersionComparisonDto(
            UUID modelVersionId,
            String versionLabel,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal delta,
            String formattedDelta,
            BigDecimal deltaPercent,
            String formattedDeltaPercent,
            String deltaDirection,
            String status,
            long runCount,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record MetricDetailsDto(
            String formula,
            Map<String, Object> formulaConfig,
            String description,
            String whatMeasures,
            String sourceType,
            String signalSource,
            String normalization,
            String valueType,
            String defaultAggregation
    ) {
    }

    @Builder
    public record SourceSignalDto(
            UUID signalId,
            String code,
            String displayName,
            String signalType,
            String sourceCode,
            String sourceName,
            String sourceType,
            String owner,
            String role,
            BigDecimal confidence,
            String qualityStatus,
            Long freshnessSeconds,
            BigDecimal missingRate,
            OffsetDateTime lastSeenAt,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record ScoreContributionDto(
            BigDecimal weightPercent,
            String formattedWeightPercent,
            BigDecimal contribution,
            String formattedContribution,
            String status
    ) {
    }

    @Builder
    public record RelatedMetricDto(
            String metricCode,
            String metricName,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            BigDecimal delta,
            String formattedDelta,
            String deltaDirection,
            String status,
            String formattedBaselineValue
    ) {
    }

    @Builder
    public record MetricAnomalyDto(
            String code,
            String title,
            String severity,
            OffsetDateTime detectedAt,
            String segmentType,
            String segmentName,
            BigDecimal actualValue,
            String formattedActualValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal thresholdValue,
            String formattedThresholdValue,
            String explanation,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record TokenCorrelationDto(
            String coefficientType,
            BigDecimal coefficient,
            String formattedCoefficient,
            int sampleSize,
            boolean sufficientData,
            String explanation,
            List<TokenCorrelationPointDto> points
    ) {
    }

    @Builder
    public record TokenCorrelationPointDto(
            UUID runId,
            OffsetDateTime timestamp,
            String agentName,
            String modelName,
            BigDecimal latencyValue,
            String formattedLatencyValue,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            String status,
            String inspectorPath
    ) {
    }

    @Builder
    public record AnalysisPanelDto(
            List<AnalysisInsightDto> detectedAnomalies,
            List<AffectedEntityDto> affectedAgents,
            List<AffectedEntityDto> affectedModels,
            List<AnalysisInsightDto> possibleCauses,
            List<RecommendedActionDto> recommendedActions,
            List<RelatedLinkDto> relatedLinks
    ) {
    }

    @Builder
    public record AnalysisInsightDto(
            String code,
            String title,
            String description,
            String severity,
            Map<String, Object> context
    ) {
    }

    @Builder
    public record AffectedEntityDto(
            String entityType,
            String code,
            String name,
            BigDecimal impactValue,
            String formattedImpactValue,
            BigDecimal delta,
            String formattedDelta,
            long runCount,
            BigDecimal sharePercent,
            String formattedSharePercent,
            String status,
            Map<String, String> drillDownParams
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
    public record RecommendedActionDto(
            String code,
            String title,
            String description,
            String priority,
            String metricCode,
            String segmentType,
            String segmentName,
            String sourceAnomalyCode,
            Map<String, Object> expectedImpact,
            String status,
            String assignedTo,
            OffsetDateTime dueAt,
            String lastComment,
            OffsetDateTime lastStatusChangedAt,
            OffsetDateTime completedAt,
            OffsetDateTime closedAt,
            Map<String, Object> actualImpact
    ) {
    }

    @Builder
    public record ThresholdProfileDto(
            UUID profileId,
            String profileCode,
            String profileLabel,
            BigDecimal target,
            BigDecimal warning,
            BigDecimal critical,
            String formattedTarget,
            String formattedWarning,
            String formattedCritical,
            boolean hardGate,
            String normalization,
            String source
    ) {
    }

    @Builder
    public record DataQualityDto(
            String status,
            int currentSamples,
            int baselineSamples,
            int currentAttempts,
            int baselineAttempts,
            int missingCurrentValues,
            int missingBaselineValues,
            int sourceSignalCount,
            int staleSignalCount,
            int missingSignalCount,
            OffsetDateTime latestMetricAt,
            OffsetDateTime latestAttemptAt,
            OffsetDateTime latestSignalAt,
            List<CollectionIssueDto> collectionIssues,
            List<String> warnings
    ) {
    }

    @Builder
    public record CollectionIssueDto(
            String reason,
            int count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int limit,
            int returnedLatestRuns,
            int totalMetricResults,
            int totalBaselineResults,
            int totalMetricAttempts,
            int totalBaselineAttempts
    ) {
    }
}
