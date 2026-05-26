package com.svedentsov.qa.agentops.api.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AgentOpsBaselineComparisonResponse(
        List<BreadcrumbDto> breadcrumbs,
        List<TabDto> tabs,
        ContextDto context,
        RunPairDto runs,
        List<MetricRowDto> metrics,
        RecommendationDto recommendation,
        ComparisonDetailsDto details,
        ResponsePreviewDto responsePreview,
        List<AssertionTransitionDto> assertions,
        List<FailedMetricDto> failedMetrics,
        List<MetricDrillDownDto> metricDrillDown,
        List<CaseComparisonDto> caseComparisons,
        ScoreDistributionDto scoreDistribution,
        List<ScoreHistoryPointDto> scoreHistory,
        BaselineFreshnessDto baselineFreshness,
        List<AuditEventDto> auditTrail,
        List<ActionDto> actions,
        PageStateDto pageState,
        OffsetDateTime generatedAt
) {

    public record BreadcrumbDto(
            String label,
            String path,
            boolean current
    ) {
    }

    public record TabDto(
            String key,
            String label,
            boolean active,
            boolean enabled,
            Integer badgeCount
    ) {
    }

    public record ContextDto(
            String scenarioName,
            UUID scenarioId,
            String scenarioCode,
            String agentName,
            String agentTitle,
            String modelName,
            String promptVersion,
            String datasetName,
            String environment,
            String ownerName,
            String teamName
    ) {
    }

    public record RunPairDto(
            RunSideDto candidate,
            RunSideDto baseline
    ) {
    }

    public record RunSideDto(
            UUID runId,
            String role,
            String title,
            String status,
            String verdict,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String environment,
            String ownerName,
            Double totalScore,
            Double passRate,
            Double latencySeconds,
            Double estimatedCostUsd,
            Integer totalTokens,
            boolean baseline
    ) {
    }

    public record MetricRowDto(
            String key,
            String label,
            String unit,
            MetricValueDto candidate,
            MetricValueDto baseline,
            Double absoluteDelta,
            String absoluteDeltaDisplay,
            Double percentDelta,
            String percentDeltaDisplay,
            String confidenceInterval,
            Double pValue,
            String significanceLabel,
            String direction,
            String trend,
            String severity,
            boolean lowerIsBetter
    ) {
    }

    public record MetricValueDto(
            Double numeric,
            String display
    ) {
    }

    public record RecommendationDto(
            String decision,
            String tone,
            String title,
            String message,
            String primaryActionLabel,
            boolean primaryActionEnabled,
            String confidenceLevel,
            Double confidenceScore,
            List<String> reasons
    ) {
    }

    public record ComparisonDetailsDto(
            int candidateSampleSize,
            int baselineSampleSize,
            int matchedCount,
            int unmatchedCount,
            String method,
            String multiplicityCorrection,
            String unitOfAnalysis,
            String stratification,
            String configurationPath
    ) {
    }

    public record ResponsePreviewDto(
            String requestId,
            String promptSnippet,
            String candidateAnswer,
            String baselineAnswer,
            int differenceCount,
            String selectedExampleLabel,
            List<ResponseDiffSegmentDto> diffSegments
    ) {
    }

    public record ResponseDiffSegmentDto(
            String type,
            String candidateText,
            String baselineText
    ) {
    }

    public record AssertionTransitionDto(
            String code,
            String title,
            String baselineStatus,
            String candidateStatus,
            String transition,
            String tone,
            boolean changed,
            boolean blocking,
            String summary
    ) {
    }

    public record FailedMetricDto(
            String key,
            String label,
            String candidateValue,
            String baselineValue,
            String delta,
            String severity
    ) {
    }

    public record MetricDrillDownDto(
            String metricKey,
            String title,
            String severity,
            List<String> reasons,
            List<CaseEvidenceDto> cases,
            List<String> relatedAssertions,
            List<String> artifactRefs
    ) {
    }

    public record CaseEvidenceDto(
            String caseKey,
            String title,
            String candidateStatus,
            String baselineStatus,
            Double candidateScore,
            Double baselineScore,
            String deltaDisplay,
            String severity
    ) {
    }

    public record CaseComparisonDto(
            String caseKey,
            String title,
            String candidateStatus,
            String baselineStatus,
            Double candidateScore,
            Double baselineScore,
            String deltaDisplay,
            boolean matched,
            boolean changed,
            String severity
    ) {
    }

    public record ScoreDistributionDto(
            List<DistributionPointDto> candidate,
            List<DistributionPointDto> baseline
    ) {
    }

    public record DistributionPointDto(
            String label,
            Double value
    ) {
    }

    public record ScoreHistoryPointDto(
            UUID runId,
            OffsetDateTime startedAt,
            Double score,
            String verdict,
            boolean candidate,
            boolean baseline
    ) {
    }

    public record BaselineFreshnessDto(
            String status,
            String label,
            String message,
            long ageDays,
            boolean promptChanged,
            boolean modelChanged,
            boolean datasetChanged,
            List<String> reasons
    ) {
    }

    public record AuditEventDto(
            String action,
            String actor,
            OffsetDateTime createdAt,
            String summary,
            Map<String, Object> details
    ) {
    }

    public record ActionDto(
            String code,
            String label,
            String tone,
            boolean enabled,
            String path,
            String disabledReason
    ) {
    }

    public record PageStateDto(
            String status,
            boolean baselineFound,
            boolean candidateFound,
            boolean terminal,
            List<String> warnings,
            Map<String, Object> metadata
    ) {
    }

    public record PromotionResultDto(
            UUID baselineId,
            UUID runId,
            String baselineVersion,
            String status,
            String approvedBy,
            OffsetDateTime approvedAt
    ) {
    }
}
