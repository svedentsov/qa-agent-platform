package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record NormalizationWorkbenchResponse(
        UUID modelId,
        String modelName,
        UUID modelVersionId,
        String modelVersion,
        String versionStatus,
        String formula,
        OffsetDateTime generatedAt,
        List<VersionOptionDto> versions,
        List<MetricRowDto> rows,
        List<DistributionDto> distributions,
        ScoreSummaryDto scoreSummary,
        FormulaGuideDto formulaGuide,
        WorkbenchSummaryDto summary
) {

    @Builder
    public record VersionOptionDto(
            UUID id,
            String version,
            String status,
            boolean selected,
            OffsetDateTime publishedAt,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record MetricRowDto(
            int index,
            UUID ruleId,
            UUID metricId,
            UUID groupId,
            String metricCode,
            String metricName,
            String metricDescription,
            String rawSignalCode,
            String rawSignalName,
            String rawSignalRole,
            BigDecimal rawSignalConfidence,
            String unit,
            String direction,
            String directionLabel,
            String normalization,
            String normalizationLabel,
            String displayFormula,
            BigDecimal minBound,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            BigDecimal maxBound,
            boolean clampEnabled,
            boolean invertEnabled,
            BigDecimal weightPercent,
            BigDecimal exampleRawValue,
            BigDecimal normalizedScoreExample,
            BigDecimal contributionExample,
            String status,
            String groupCode,
            String groupName,
            String groupColor,
            String impactMode,
            boolean hardGate,
            String gateMode,
            String hardGateAction,
            boolean included,
            int sortOrder,
            ControlRangeDto controlRange
    ) {
    }

    @Builder
    public record ControlRangeDto(
            BigDecimal min,
            BigDecimal max,
            BigDecimal step,
            BigDecimal defaultValue
    ) {
    }

    @Builder
    public record DistributionDto(
            String metricCode,
            String metricName,
            String unit,
            boolean empty,
            int sampleCount,
            BigDecimal min,
            BigDecimal max,
            BigDecimal p50,
            BigDecimal p95,
            List<DistributionBinDto> bins
    ) {
    }

    @Builder
    public record DistributionBinDto(
            BigDecimal start,
            BigDecimal end,
            long count
    ) {
    }

    @Builder
    public record ScoreSummaryDto(
            BigDecimal totalScore,
            BigDecimal totalScoreRatio,
            String verdict,
            String title,
            String message,
            int hardGatesPassed,
            int hardGatesTotal,
            List<ScoringSimulationResponse.ContributionDto> topNegativeContributors
    ) {
    }

    @Builder
    public record FormulaGuideDto(
            String lowerIsBetterFormula,
            String higherIsBetterFormula,
            String targetRangeFormula,
            String booleanFormula,
            String clampRule,
            String invertRule,
            String finalFormula
    ) {
    }

    @Builder
    public record WorkbenchSummaryDto(
            int metricCount,
            int normalizedMetricCount,
            int hardGateCount,
            BigDecimal totalWeightPercent,
            boolean hasDistributionData
    ) {
    }
}
