package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RagEvaluationDashboardResponse(
        RagEvaluationHeaderDto header,
        RagEvaluationFiltersDto filters,
        List<RagScenarioPackageCardDto> scenarioPackages,
        RagMetricTableDto metrics,
        RagAnswerPanelDto answerPanel,
        RagScoreSummaryDto scoreSummary,
        List<RagMetricContributionDto> metricContributions,
        List<RagQualityCheckDto> checks,
        RagMetricDrilldownDto metricDrilldown,
        List<RagVersionComparisonDto> versionComparison,
        RagEvaluationPageMetaDto pageMeta
) {

    @Builder
    public record RagEvaluationHeaderDto(
            String title,
            String subtitle,
            String periodLabel,
            String comparePeriodLabel,
            OffsetDateTime updatedAt,
            String dataFreshnessStatus
    ) {
    }

    @Builder
    public record RagEvaluationFiltersDto(
            List<RagFilterOptionDto> agents,
            List<RagFilterOptionDto> versions,
            List<RagFilterOptionDto> scenarioPackages,
            List<RagFilterOptionDto> segments,
            List<RagFilterOptionDto> environments,
            RagSelectedFiltersDto selected
    ) {
    }

    @Builder
    public record RagFilterOptionDto(
            String value,
            String label
    ) {
    }

    @Builder
    public record RagSelectedFiltersDto(
            UUID projectId,
            String agentName,
            UUID modelVersionId,
            String environment,
            String scenarioPackageCode,
            String segment,
            OffsetDateTime start,
            OffsetDateTime end,
            OffsetDateTime compareStart,
            OffsetDateTime compareEnd,
            UUID selectedRunId,
            String selectedMetricCode,
            String selectedScenarioCode
    ) {
    }

    @Builder
    public record RagScenarioPackageCardDto(
            String code,
            String title,
            int questionCount,
            BigDecimal score,
            BigDecimal delta,
            String trend,
            String status,
            String iconKey
    ) {
    }

    @Builder
    public record RagMetricTableDto(
            List<RagMetricGroupDto> groups,
            List<RagMetricRowDto> rows,
            List<RagMetricLegendItemDto> legend
    ) {
    }

    @Builder
    public record RagMetricGroupDto(
            String code,
            String title,
            BigDecimal weight,
            String colorToken,
            String iconKey
    ) {
    }

    @Builder
    public record RagMetricRowDto(
            String groupCode,
            String metricCode,
            String metricName,
            String formulaLabel,
            String sourceLabel,
            String sourceSignalCode,
            String type,
            String targetLabel,
            BigDecimal value,
            BigDecimal delta,
            String direction,
            String quality,
            String status,
            boolean selected
    ) {
    }

    @Builder
    public record RagMetricLegendItemDto(
            String code,
            String label,
            String colorToken
    ) {
    }

    @Builder
    public record RagAnswerPanelDto(
            List<RagPanelTabDto> tabs,
            String activeTab,
            String request,
            String scenario,
            UUID runId,
            String answer,
            List<RagCitationDto> citations,
            List<RagTraceItemDto> trace,
            List<RagSignalItemDto> signals,
            RagEvidenceSummaryDto evidenceSummary,
            Map<String, Object> jsonPreview
    ) {
    }

    @Builder
    public record RagEvidenceSummaryDto(
            int citationCount,
            int artifactCount,
            int evidenceLinkCount,
            int traceEventCount,
            int signalCount,
            String inspectorPath,
            String evidenceTracePath
    ) {
    }

    @Builder
    public record RagPanelTabDto(
            String code,
            String label,
            int count,
            String status
    ) {
    }

    @Builder
    public record RagCitationDto(
            int rank,
            String title,
            String sourceType,
            String version,
            String date,
            String page,
            String supportStatus,
            String snippet
    ) {
    }

    @Builder
    public record RagTraceItemDto(
            UUID id,
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            Long offsetMs,
            Long durationMs,
            String toolName,
            String summary
    ) {
    }

    @Builder
    public record RagSignalItemDto(
            UUID id,
            String code,
            String signalType,
            Object value,
            BigDecimal numericValue,
            String unit,
            String source,
            OffsetDateTime observedAt,
            String qualityStatus
    ) {
    }

    @Builder
    public record RagScoreSummaryDto(
            BigDecimal weightedScore,
            String grade,
            String gradeLabel,
            BigDecimal scoreDelta,
            List<String> mainReasons
    ) {
    }

    @Builder
    public record RagMetricContributionDto(
            String groupCode,
            String groupName,
            BigDecimal weight,
            BigDecimal score,
            BigDecimal contribution,
            BigDecimal delta
    ) {
    }

    @Builder
    public record RagQualityCheckDto(
            String checkCode,
            String title,
            String status,
            BigDecimal value,
            String details,
            String severity
    ) {
    }

    @Builder
    public record RagMetricDrilldownDto(
            String metricCode,
            String metricName,
            List<RagMetricDrilldownRunDto> worstRuns,
            List<String> insights
    ) {
    }

    @Builder
    public record RagMetricDrilldownRunDto(
            UUID runId,
            String agentName,
            String scenarioCode,
            String scenarioName,
            String environment,
            OffsetDateTime startedAt,
            BigDecimal value,
            String status,
            String details,
            String inspectorPath,
            String evidenceTracePath
    ) {
    }

    @Builder
    public record RagVersionComparisonDto(
            UUID modelVersionId,
            String versionLabel,
            BigDecimal score,
            BigDecimal delta,
            int runCount,
            String status
    ) {
    }

    @Builder
    public record RagEvaluationPageMetaDto(
            boolean hasBaseline,
            boolean hasSampleRun,
            boolean partialData,
            List<String> warnings,
            List<String> emptyReasons
    ) {
    }
}
