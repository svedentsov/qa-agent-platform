package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentEvaluationPanelResponse(
        HeaderDto header,
        ContextDto context,
        List<AgentCatalogGroupDto> agentCatalog,
        List<KpiDto> kpis,
        List<SecondaryMetricDto> secondaryMetrics,
        List<BaselineComparisonRowDto> baselineComparison,
        MetricProfileDto metricProfile,
        TrendPanelDto trends,
        List<QualityCheckRowDto> qualityChecks,
        TracePanelDto trace,
        DataTabsDto dataTabs,
        List<ArtifactDto> artifacts,
        List<RunHistoryRowDto> runHistory,
        List<FailedAssertionDto> failedAssertions,
        ScenarioCoverageDto scenarioCoverage,
        List<PanelRecommendationDto> recommendations,
        RelatedEntitiesDto relatedEntities,
        VerdictRailDto verdictRail,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderDto(
            UUID runId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String scenario,
            String modelName,
            String environment,
            String status,
            String verdict,
            OffsetDateTime startedAt,
            OffsetDateTime calculatedAt,
            Long durationMs,
            BigDecimal totalScore,
            BigDecimal adjustedScore,
            BigDecimal confidence
    ) {
    }

    @Builder
    public record ContextDto(
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            OffsetDateTime compareStart,
            OffsetDateTime compareEnd,
            String selectedSignalCode,
            String selectedMetricCode,
            boolean includeTracePayload,
            boolean baselineFound,
            String dataQualityStatus,
            List<String> dataQualityWarnings
    ) {
    }

    @Builder
    public record AgentCatalogGroupDto(
            String level,
            String title,
            int total,
            List<AgentCatalogItemDto> agents
    ) {
    }

    @Builder
    public record AgentCatalogItemDto(
            String name,
            String description,
            String implementationClass,
            String level,
            String categoryCode,
            String categoryLabel,
            List<String> tags,
            String promptTemplateName,
            UUID lastRunId,
            String lastRunAt,
            boolean selected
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
            String deltaUnit,
            String deltaDirection,
            String severity,
            String statusLabel,
            String source
    ) {
    }

    @Builder
    public record SecondaryMetricDto(
            String key,
            String label,
            String value,
            String unit,
            String severity,
            String source
    ) {
    }

    @Builder
    public record BaselineComparisonRowDto(
            String metricKey,
            String label,
            BigDecimal baselineValue,
            BigDecimal currentValue,
            BigDecimal absoluteDelta,
            BigDecimal percentDelta,
            String deltaDirection,
            String severity,
            String source
    ) {
    }

    @Builder
    public record MetricProfileDto(
            List<MetricProfileAxisDto> axes,
            List<MetricProfileAxisDto> baselineAxes
    ) {
    }

    @Builder
    public record MetricProfileAxisDto(
            String key,
            String label,
            BigDecimal value,
            BigDecimal baselineValue,
            String severity
    ) {
    }

    @Builder
    public record TrendPanelDto(
            List<TrendSeriesDto> series
    ) {
    }

    @Builder
    public record TrendSeriesDto(
            String key,
            String label,
            String unit,
            String severity,
            List<TrendPointDto> points
    ) {
    }

    @Builder
    public record TrendPointDto(
            OffsetDateTime timestamp,
            BigDecimal value
    ) {
    }

    @Builder
    public record QualityCheckRowDto(
            String code,
            String name,
            String source,
            String severity,
            String status,
            String badgeLabel,
            String description,
            String signalCode,
            String metricCode,
            Object actualValue,
            Object expectedValue,
            BigDecimal scoreImpact,
            boolean blocking
    ) {
    }

    @Builder
    public record TracePanelDto(
            TraceSummaryDto summary,
            List<TraceTimelineRowDto> timeline,
            List<ToolCallRowDto> toolCalls
    ) {
    }

    @Builder
    public record TraceSummaryDto(
            int eventCount,
            int toolCallCount,
            Long durationMs,
            String status
    ) {
    }

    @Builder
    public record TraceTimelineRowDto(
            String id,
            String parentId,
            String type,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record ToolCallRowDto(
            String id,
            String name,
            String status,
            OffsetDateTime startedAt,
            Long offsetMs,
            Long durationMs,
            String inputSummary,
            String outputSummary,
            String errorMessage,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record DataTabsDto(
            Map<String, Object> input,
            Map<String, Object> output,
            List<RunInspectorResponse.SignalValueDto> rawSignals,
            List<RunInspectorResponse.SignalValueDto> derivedSignals,
            List<RunInspectorResponse.MetricImpactDto> metricsImpact,
            List<RunInspectorResponse.ExtractedSignalRowDto> extractedSignals,
            RunInspectorResponse.SelectedContextDto selectedContext
    ) {
    }

    @Builder
    public record ArtifactDto(
            UUID id,
            UUID runId,
            String artifactType,
            String name,
            String uri,
            String contentHash,
            Map<String, Object> metadata,
            OffsetDateTime createdAt,
            String source
    ) {
    }

    @Builder
    public record RunHistoryRowDto(
            UUID runId,
            String status,
            String verdict,
            OffsetDateTime startedAt,
            Long durationMs,
            BigDecimal costUsd,
            Integer totalTokens,
            BigDecimal totalScore,
            BigDecimal scoreDelta,
            String modelName
    ) {
    }

    @Builder
    public record FailedAssertionDto(
            String code,
            String title,
            String source,
            String severity,
            String status,
            Object expectedValue,
            Object actualValue,
            String scenarioCode,
            String metricCode,
            String signalCode
    ) {
    }

    @Builder
    public record ScenarioCoverageDto(
            int total,
            int passed,
            int warning,
            int failed,
            List<String> metricColumns,
            List<ScenarioCoverageRowDto> rows
    ) {
    }

    @Builder
    public record ScenarioCoverageRowDto(
            UUID scenarioId,
            String scenarioCode,
            String title,
            String status,
            BigDecimal score,
            String verdict,
            String riskLevel,
            boolean escalationRequired,
            List<ScenarioCoverageCellDto> cells
    ) {
    }

    @Builder
    public record ScenarioCoverageCellDto(
            String metricKey,
            String status,
            BigDecimal value,
            String label
    ) {
    }

    @Builder
    public record PanelRecommendationDto(
            String code,
            String title,
            String description,
            String priority,
            String status,
            String metricCode,
            String signalCode,
            BigDecimal expectedImpact,
            UUID sourceId
    ) {
    }

    @Builder
    public record RelatedEntitiesDto(
            List<RelatedEntityDto> requirements,
            List<RelatedEntityDto> testCases,
            List<RelatedEntityDto> documents,
            List<RelatedEntityDto> tools,
            List<RelatedEntityDto> childAgents
    ) {
    }

    @Builder
    public record RelatedEntityDto(
            String id,
            String label,
            String type,
            String status,
            String relation,
            String uri
    ) {
    }

    @Builder
    public record VerdictRailDto(
            String verdict,
            String status,
            BigDecimal score,
            BigDecimal maxScore,
            String title,
            String message,
            boolean canApproveBaseline,
            RegressionRiskDto regressionRisk,
            List<String> blockers,
            List<WeightedScoreDto> weightedScores
    ) {
    }

    @Builder
    public record RegressionRiskDto(
            BigDecimal value,
            String status,
            String label,
            String formula,
            List<String> blockers
    ) {
    }

    @Builder
    public record WeightedScoreDto(
            String key,
            String label,
            BigDecimal value,
            BigDecimal weightPercent,
            String severity
    ) {
    }

    @Builder
    public record PageMetaDto(
            OffsetDateTime generatedAt,
            int kpiCount,
            int checkCount,
            int failedAssertionCount,
            int artifactCount,
            int runHistoryCount
    ) {
    }
}
