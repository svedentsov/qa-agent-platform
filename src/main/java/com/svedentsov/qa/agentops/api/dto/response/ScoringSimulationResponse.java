package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder(toBuilder = true)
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
        SimulationSummaryDto summary,
        DecisionSummaryDto decisionSummary,
        List<MetricSensitivityDto> metricSensitivity,
        FormulaExplanationDto formulaExplanation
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
            String hardGateAction,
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

    @Builder
    public record DecisionSummaryDto(
            String status,
            String title,
            String message,
            String blockingReason,
            List<String> failedGateCodes,
            List<String> conditionalGateCodes,
            List<String> warningGateCodes
    ) {
    }

    @Builder
    public record MetricSensitivityDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal baseValue,
            BigDecimal minusValue,
            BigDecimal plusValue,
            BigDecimal minusScoreDelta,
            BigDecimal plusScoreDelta,
            BigDecimal maxAbsImpact,
            String direction,
            String unit
    ) {
    }

    @Builder
    public record FormulaExplanationDto(
            String finalFormula,
            String groupFormula,
            String normalizationFormula,
            String verdictFormula,
            String scoreScale,
            List<NormalizationRuleDto> normalizationRules,
            List<WeightExplanationDto> weights
    ) {
    }

    @Builder
    public record NormalizationRuleDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            String type,
            String direction,
            String formula,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            String unit,
            boolean normalizationApplied
    ) {
    }

    @Builder
    public record WeightExplanationDto(
            String scope,
            UUID id,
            String code,
            String name,
            String groupCode,
            BigDecimal weightPercent,
            BigDecimal effectiveWeightPercent,
            String impactMode,
            BigDecimal impactWeightFactor,
            String aggregation,
            boolean included
    ) {
    }
}
