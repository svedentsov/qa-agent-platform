package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScoringSimulationResponse(
        UUID modelVersionId,
        String modelVersion,
        UUID sourceRunId,
        BigDecimal totalScore,
        BigDecimal totalScoreRatio,
        String scoreScale,
        String verdict,
        List<GroupScoreDto> groupScores,
        List<MetricScoreDto> metricScores,
        List<HardGateResultDto> hardGateResults,
        SimulationSummaryDto summary
) {

    @Builder
    public record GroupScoreDto(
            UUID groupId,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal effectiveWeightPercent,
            BigDecimal contribution,
            String status,
            String impactMode,
            List<String> scenarioTypes,
            boolean normalizationApplied,
            boolean hardGate,
            String reason
    ) {
    }

    @Builder
    public record MetricScoreDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal effectiveWeightPercent,
            BigDecimal contribution,
            String status,
            String impactMode,
            List<String> scenarioTypes,
            boolean normalizationApplied,
            boolean hardGate,
            String reason
    ) {
    }

    @Builder
    public record HardGateResultDto(
            UUID metricId,
            String metricCode,
            String metricName,
            UUID groupId,
            String groupCode,
            String groupName,
            String scope,
            BigDecimal rawValue,
            BigDecimal failThreshold,
            boolean passed,
            String gateMode,
            String operator,
            String thresholdLabel,
            BigDecimal actualValue,
            String status,
            String statusLabel,
            String reason
    ) {
    }

    @Builder
    public record SimulationSummaryDto(
            int hardGatesPassed,
            int hardGatesTotal,
            int metricsBelowWarn,
            int metricsBelowFail,
            int observabilityOnlyMetrics,
            int partialImpactMetrics,
            List<ContributionDto> topNegativeContributors,
            List<ContributionDto> topPositiveContributors,
            List<GroupBreakdownDto> groupBreakdown
    ) {
    }

    @Builder
    public record ContributionDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal contribution,
            BigDecimal contributionLoss,
            String status
    ) {
    }

    @Builder
    public record GroupBreakdownDto(
            UUID groupId,
            String groupCode,
            String groupName,
            BigDecimal weightPercent,
            BigDecimal contribution,
            BigDecimal normalizedScore,
            String status
    ) {
    }
}
