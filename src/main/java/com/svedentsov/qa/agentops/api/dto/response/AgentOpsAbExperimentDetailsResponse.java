package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsAbExperimentDetailsResponse(
        HeaderDto header,
        List<VariantPaneDto> variants,
        List<MetricComparisonRowDto> metrics,
        TrendPanelDto trend,
        List<ProblemCaseDto> problemCases,
        RecommendationPanelDto recommendations,
        PromptDiffDto promptDiff,
        RunProgressDto runProgress,
        ActionStateDto actions
) {

    @Builder
    public record HeaderDto(
            UUID id,
            UUID projectId,
            String code,
            String name,
            String description,
            String experimentType,
            String scenarioName,
            String status,
            String environment,
            String packageCode,
            String agentName,
            String agentLevel,
            String language,
            String modelName,
            BigDecimal temperature,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String ownerName,
            BigDecimal confidence,
            UUID currentRunId,
            UUID winningVariantId,
            Map<String, Object> summary,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record VariantPaneDto(
            UUID id,
            String role,
            String label,
            String versionLabel,
            UUID modelVersionId,
            UUID promptId,
            String promptVersion,
            String promptTitle,
            String promptContent,
            Map<String, Object> promptVariables,
            String authorName,
            int tokenCount,
            BigDecimal tokenDeltaPercent,
            boolean primaryVariant
    ) {
    }

    @Builder
    public record MetricComparisonRowDto(
            String metricCode,
            String metricName,
            String unit,
            String direction,
            BigDecimal baselineValue,
            BigDecimal variantValue,
            BigDecimal deltaValue,
            BigDecimal deltaPercent,
            String status,
            List<BigDecimal> sparkline
    ) {
    }

    @Builder
    public record TrendPanelDto(
            String title,
            String metricCode,
            String baselineLabel,
            String variantLabel,
            List<TrendPointDto> points
    ) {
    }

    @Builder
    public record TrendPointDto(
            String label,
            BigDecimal baseline,
            BigDecimal variant
    ) {
    }

    @Builder
    public record ProblemCaseDto(
            String question,
            String baselineResult,
            String variantResult,
            String problemType,
            String priority,
            String inspectorPath
    ) {
    }

    @Builder
    public record RecommendationPanelDto(
            String verdict,
            BigDecimal confidence,
            List<RecommendationItemDto> items
    ) {
    }

    @Builder
    public record RecommendationItemDto(
            String text,
            String tone
    ) {
    }

    @Builder
    public record PromptDiffDto(
            UUID baselineVariantId,
            UUID variantVariantId,
            List<PromptDiffLineDto> lines
    ) {
    }

    @Builder
    public record PromptDiffLineDto(
            int baselineLine,
            int variantLine,
            String type,
            String content
    ) {
    }

    @Builder
    public record RunProgressDto(
            UUID runId,
            String status,
            BigDecimal progressPercent,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String errorMessage,
            List<RunProgressStepDto> steps
    ) {
    }

    @Builder
    public record RunProgressStepDto(
            String stepKey,
            int order,
            String title,
            String description,
            String status,
            BigDecimal progressPercent,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt
    ) {
    }

    @Builder
    public record ActionStateDto(
            boolean canLaunchRun,
            boolean canPromoteVariant,
            boolean canCancelRun,
            String promoteDisabledReason
    ) {
    }
}
