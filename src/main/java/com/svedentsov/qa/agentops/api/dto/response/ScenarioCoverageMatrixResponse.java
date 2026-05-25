package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioCoverageMatrixResponse(
        HeaderDto header,
        SummaryDto summary,
        FiltersDto filters,
        List<KpiDto> kpis,
        List<DimensionColumnDto> columns,
        List<AgentCoverageRowDto> rows,
        RecommendationRailDto recommendations,
        BottomInsightsDto insights,
        SelectedCellDto selectedCell,
        CoverageFormulaDto formula,
        MatrixViewDto view
) {

    @Builder
    public record HeaderDto(
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            OffsetDateTime updatedAt,
            String environment,
            String version,
            String title,
            String subtitle
    ) {
    }

    @Builder
    public record SummaryDto(
            int totalAgents,
            int activeAgents,
            int totalScenarios,
            int uniqueScenarios,
            int staleScenarios,
            int duplicateScenarios,
            int criticalAgents,
            int problemRows,
            int problemCells,
            BigDecimal averageCoveragePercent,
            BigDecimal coverageGapPercent,
            BigDecimal targetCoveragePercent
    ) {
    }

    @Builder
    public record FiltersDto(
            List<String> environments,
            List<String> versions,
            List<String> agentLevels,
            List<String> agentGroups,
            List<String> agents,
            List<String> domains,
            List<String> checkTypes,
            List<String> tags,
            List<String> risks,
            List<String> groupings
    ) {
    }

    @Builder
    public record KpiDto(
            String key,
            String title,
            String value,
            String formattedValue,
            BigDecimal delta,
            String deltaLabel,
            String severity,
            String meta,
            String icon
    ) {
    }

    @Builder
    public record DimensionColumnDto(
            String key,
            String label,
            String description,
            BigDecimal targetCoveragePercent,
            int targetScenarioCount,
            BigDecimal weight,
            boolean enabled
    ) {
    }

    @Builder
    public record AgentCoverageRowDto(
            String rowId,
            String parentRowId,
            String rowType,
            String name,
            String displayName,
            String agentLevel,
            String groupName,
            int depth,
            int childCount,
            boolean active,
            boolean problem,
            String riskLevel,
            int totalScenarios,
            List<CoverageCellDto> cells,
            TotalCoverageDto totalCoverage
    ) {
    }

    @Builder
    public record CoverageCellDto(
            String cellId,
            String rowId,
            String dimensionKey,
            BigDecimal coveragePercent,
            String status,
            String riskLevel,
            int scenarioCount,
            int targetScenarioCount,
            int freshScenarioCount,
            int staleScenarioCount,
            int passedScenarioCount,
            int failedScenarioCount,
            int duplicateScenarioCount,
            OffsetDateTime lastRunAt,
            BigDecimal gapPercentPoints,
            FormulaBreakdownDto formula,
            DataQualityDto dataQuality,
            String accessibilityLabel
    ) {
    }

    @Builder
    public record TotalCoverageDto(
            BigDecimal coveragePercent,
            String status,
            String riskLevel,
            int scenarioCount,
            int targetScenarioCount,
            int staleScenarioCount,
            int failedScenarioCount,
            int duplicateScenarioCount
    ) {
    }

    @Builder
    public record RecommendationRailDto(
            List<RecommendationItemDto> missingTests,
            List<RecommendationItemDto> weakDomains,
            List<RecommendationItemDto> duplicateScenarios,
            List<RecommendationItemDto> highRiskAgents,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record RecommendationItemDto(
            String id,
            String title,
            String description,
            String severity,
            String entityType,
            String entityId,
            String agentName,
            String agentLevel,
            String dimensionKey,
            BigDecimal coveragePercent,
            BigDecimal impactPercentPoints,
            String effort,
            BigDecimal priorityScore,
            String priorityLabel,
            String impactLabel,
            int count,
            String actionLabel,
            String targetPath
    ) {
    }

    @Builder
    public record BottomInsightsDto(
            List<TrendPointDto> coverageTrend,
            List<RiskDistributionDto> riskDistribution,
            List<LevelCoverageDto> levelCoverage,
            List<RunActivityDto> runActivity,
            List<EnvironmentStatusDto> environmentStatuses,
            List<FreshnessBucketDto> freshnessBuckets,
            List<DimensionTrendPointDto> dimensionTrends,
            PeriodComparisonDto periodComparison
    ) {
    }

    @Builder
    public record TrendPointDto(
            LocalDate date,
            BigDecimal averageCoveragePercent,
            BigDecimal targetCoveragePercent,
            BigDecimal gapPercent
    ) {
    }

    @Builder
    public record RiskDistributionDto(
            String riskLevel,
            int count,
            BigDecimal percent,
            String color
    ) {
    }

    @Builder
    public record LevelCoverageDto(
            String agentLevel,
            BigDecimal coveragePercent,
            String status,
            int agentCount
    ) {
    }

    @Builder
    public record RunActivityDto(
            LocalDate date,
            int total,
            int passed,
            int failed,
            int running
    ) {
    }

    @Builder
    public record EnvironmentStatusDto(
            String environment,
            String status,
            int runCount,
            OffsetDateTime lastRunAt
    ) {
    }

    @Builder
    public record FreshnessBucketDto(
            String key,
            String label,
            int count,
            BigDecimal percent,
            String color
    ) {
    }

    @Builder
    public record DimensionTrendPointDto(
            LocalDate date,
            String agentName,
            String agentLevel,
            String dimensionKey,
            BigDecimal coveragePercent,
            int scenarioCount
    ) {
    }

    @Builder
    public record PeriodComparisonDto(
            BigDecimal currentCoveragePercent,
            BigDecimal previousCoveragePercent,
            BigDecimal deltaPercentPoints,
            int currentScenarioCount,
            int previousScenarioCount,
            int scenarioDelta,
            String label,
            String status
    ) {
    }

    @Builder
    public record SelectedCellDto(
            String cellId,
            String rowId,
            String rowName,
            String rowType,
            String agentName,
            String agentLevel,
            String dimensionKey,
            String dimensionLabel,
            BigDecimal coveragePercent,
            String status,
            String riskLevel,
            int scenarioCount,
            int targetScenarioCount,
            int missingScenarioCount,
            FormulaBreakdownDto formula,
            DataQualityDto dataQuality,
            List<ScenarioDetailDto> scenarios,
            List<String> missingScenarioTypes,
            List<RelatedRunDto> relatedRuns,
            List<RecommendationItemDto> actions
    ) {
    }

    @Builder
    public record ScenarioDetailDto(
            String scenarioId,
            String sourceType,
            String code,
            String name,
            String domain,
            String checkType,
            List<String> dimensions,
            List<String> tags,
            List<String> riskTags,
            String status,
            String verdict,
            BigDecimal score,
            String riskLevel,
            boolean stale,
            boolean duplicate,
            int runCount,
            int failedCount,
            int staleAfterDays,
            String evidenceSummary,
            OffsetDateTime lastRunAt,
            String detailsPath
    ) {
    }

    @Builder
    public record RelatedRunDto(
            UUID runId,
            String agentName,
            String agentLevel,
            String status,
            OffsetDateTime startedAt,
            String inspectorPath
    ) {
    }

    @Builder
    public record MatrixViewDto(
            String grouping,
            boolean problemOnly,
            List<String> visibleDimensions,
            String density
    ) {
    }

    @Builder
    public record CoverageFormulaDto(
            BigDecimal targetCoveragePercent,
            BigDecimal warningCoveragePercent,
            BigDecimal criticalCoveragePercent,
            BigDecimal existenceWeight,
            BigDecimal freshnessWeight,
            BigDecimal passRateWeight,
            String explanation
    ) {
    }

    @Builder
    public record FormulaBreakdownDto(
            BigDecimal existencePercent,
            BigDecimal freshnessPercent,
            BigDecimal passRatePercent,
            BigDecimal existenceWeight,
            BigDecimal freshnessWeight,
            BigDecimal passRateWeight,
            BigDecimal calculatedCoveragePercent,
            String explanation
    ) {
    }

    @Builder
    public record DataQualityDto(
            String status,
            String label,
            BigDecimal confidencePercent,
            int signalsCount,
            int missingSignalsCount,
            List<String> issues
    ) {
    }
}
