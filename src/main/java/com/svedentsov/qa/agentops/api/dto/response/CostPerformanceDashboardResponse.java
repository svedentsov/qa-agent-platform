package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.Instant;
import java.util.List;

@Builder
public record CostPerformanceDashboardResponse(
        HeaderMetaDto headerMeta,
        List<KpiCardDto> kpis,
        List<TrendPointDto> costTrend,
        List<TrendPointDto> latencyTrend,
        List<SemanticUsageTrendPointDto> semanticUsageTrend,
        List<AgentGroupCostDto> agentGroupCost,
        List<AgentGroupCostTrendDto> agentGroupCostTrend,
        List<ModelComparisonRowDto> modelComparison,
        List<AgentRunRowDto> runs,
        BudgetDto budget,
        TokenComplianceDto tokenCompliance,
        List<CostAnomalyDto> costAnomalies,
        List<EfficiencyRecommendationDto> efficiencyRecommendations,
        EfficiencyIndexDto efficiencyIndex
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            int autoRefreshSeconds,
            String dataFreshness
    ) {
    }

    @Builder
    public record KpiCardDto(
            String key,
            String title,
            double value,
            String formattedValue,
            String unit,
            String secondaryValue,
            String secondaryLabel,
            Double deltaPercent,
            String deltaDirection
    ) {
    }

    @Builder
    public record TrendPointDto(
            Instant timestamp,
            Double value,
            Double secondaryValue,
            Double compareValue
    ) {
    }

    @Builder
    public record SemanticUsageTrendPointDto(
            Instant timestamp,
            long calls,
            long tokens
    ) {
    }

    @Builder
    public record AgentGroupCostDto(
            String group,
            double totalCostUsd,
            long executions,
            long totalTokens
    ) {
    }

    @Builder
    public record AgentGroupCostTrendDto(
            Instant timestamp,
            java.util.Map<String, Double> groupCosts,
            double totalCostUsd
    ) {
    }

    @Builder
    public record ModelComparisonRowDto(
            String modelName,
            long executions,
            Double successRate,
            double totalCostUsd,
            Double costPerExecutionUsd,
            long totalTokens,
            Long inputTokens,
            Long outputTokens,
            Double avgLatencySec
    ) {
    }

    @Builder
    public record AgentRunRowDto(
            String runId,
            Instant startedAt,
            String agentName,
            String agentLevel,
            String modelName,
            String status,
            Long durationMs,
            Double costUsd,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            Integer retryCount,
            String verdict,
            Double baselineCostDeltaPercent
    ) {
    }

    @Builder
    public record BudgetDto(
            double monthlyBudgetUsd,
            double usedBudgetUsd,
            double usagePercent,
            long monthlyTokenBudget,
            long usedTokens,
            double tokenUsagePercent,
            double warningThresholdPercent,
            double criticalThresholdPercent,
            String budgetSource
    ) {
    }

    @Builder
    public record TokenComplianceDto(
            double inLimitPercent,
            long inLimitTokens,
            long overLimitTokens
    ) {
    }

    @Builder
    public record CostAnomalyDto(
            String title,
            String metricName,
            Double currentValue,
            Double deviationPercent,
            String severity
    ) {
    }

    @Builder
    public record EfficiencyRecommendationDto(
            String title,
            String description,
            String type,
            Double estimatedSavingsUsd,
            Double impactPercent
    ) {
    }

    @Builder
    public record EfficiencyIndexDto(
            int totalScore,
            int costScore,
            int performanceScore,
            int reliabilityScore,
            String verdict
    ) {
    }
}
