package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record AgentMetricsDashboardResponse(
        HeaderMetaDto headerMeta,
        List<KpiDto> kpis,
        List<AgentLevelSummaryDto> levelSummaries,
        List<AgentMetricsRowDto> agents,
        List<RiskDto> topRisks,
        List<DegradingMetricDto> degradingMetrics,
        List<RecommendedActionDto> recommendedActions,
        ActionPlanSummaryDto actionPlan,
        HardGateSummaryDto hardGateSummary,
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
            boolean baselineFound,
            String dataFreshness,
            String dataQualityStatus,
            List<String> dataQualityWarnings,
            int runtimeRunCount,
            int scorecardCount,
            int tokenMeasuredRunCount,
            int costMeasuredRunCount,
            Instant latestDataAt,
            String actionPlanUrl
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
            String sourceMetricCode
    ) {
    }

    @Builder
    public record AgentLevelSummaryDto(
            String agentLevel,
            BigDecimal score,
            String status,
            BigDecimal scoreDelta,
            BigDecimal successRate,
            BigDecimal reliability,
            BigDecimal safety,
            BigDecimal p95LatencySec,
            int failures,
            int hardGateViolations,
            int agentCount,
            int runCount,
            int knownOutcomeRunCount,
            int scoredAgentCount
    ) {
    }

    @Builder
    public record AgentMetricsRowDto(
            UUID scorecardId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String modelName,
            BigDecimal score,
            String verdict,
            String scoreSource,
            List<TrendPointDto> scoreTrend,
            String executionStatus,
            int runCount,
            int knownOutcomeRunCount,
            int successfulRunCount,
            BigDecimal technicalSuccessRate,
            BigDecimal costUsd,
            Long totalTokens,
            int tokenMeasuredRunCount,
            int costMeasuredRunCount,
            BigDecimal p95LatencySec,
            int failures,
            boolean hardGateViolation,
            UUID lastRunId,
            OffsetDateTime lastRunAt,
            OffsetDateTime lastCalculatedAt
    ) {
    }

    @Builder
    public record TrendPointDto(
            OffsetDateTime timestamp,
            BigDecimal value
    ) {
    }

    @Builder
    public record RiskDto(
            String title,
            String description,
            String severity,
            String entityType,
            String entityId,
            String agentLevel,
            String metricCode,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            BigDecimal delta
    ) {
    }

    @Builder
    public record DegradingMetricDto(
            String metricCode,
            String metricName,
            String scope,
            String agentLevel,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            BigDecimal delta,
            String deltaDirection,
            String severity,
            String unit
    ) {
    }

    @Builder
    public record RecommendedActionDto(
            String code,
            String title,
            String description,
            String priority,
            String status,
            String agentLevel,
            String agentName,
            String metricCode,
            String sourceRiskTitle
    ) {
    }

    @Builder
    public record ActionPlanSummaryDto(
            int totalActions,
            int openActions,
            int inProgressActions,
            int completedActions,
            int dismissedActions,
            BigDecimal completionPercent,
            String status,
            String url
    ) {
    }

    @Builder
    public record HardGateSummaryDto(
            int totalViolations,
            Integer delta,
            List<String> violatingAgents,
            List<String> violatingMetrics,
            String highestSeverity,
            int evaluatedScorecardCount,
            String evaluationStatus,
            List<HardGateItemDto> items
    ) {
    }

    @Builder
    public record HardGateItemDto(
            UUID scorecardId,
            String agentName,
            String agentLevel,
            String metricCode,
            String metricName,
            String groupCode,
            BigDecimal rawValue,
            BigDecimal failThreshold,
            String reason,
            String severity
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
