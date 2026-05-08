package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder(toBuilder = true)
public record WhatIfSimulationResponse(
        UUID modelVersionId,
        String modelVersion,
        UUID sourceRunId,
        UUID savedScenarioId,
        String scenarioName,
        BigDecimal totalScore,
        BigDecimal totalScoreRatio,
        BigDecimal baselineTotalScore,
        BigDecimal scoreDelta,
        String scoreScale,
        String verdict,
        String baselineVerdict,
        String baselineStatus,
        DecisionSummaryDto decisionSummary,
        List<SignalValueDto> signals,
        List<DerivedSignalDto> derivedSignals,
        List<MetricMappingDto> metricMappings,
        List<ScoringSimulationResponse.GroupScoreDto> groupScores,
        List<ScoringSimulationResponse.MetricScoreDto> metricScores,
        List<ScoringSimulationResponse.HardGateResultDto> hardGateResults,
        ScoringSimulationResponse.SimulationSummaryDto scoringSummary,
        List<SensitivityDto> sensitivity,
        List<RecommendationDto> recommendations
) {

    @Builder
    public record DecisionSummaryDto(
            String status,
            String title,
            String message,
            String blockingReason,
            List<String> conditionalGateCodes,
            List<String> failedGateCodes
    ) {
    }

    @Builder
    public record SignalValueDto(
            String signalCode,
            String displayName,
            String signalType,
            BigDecimal currentValue,
            BigDecimal simulatedValue,
            BigDecimal delta,
            String unit,
            BigDecimal minValue,
            BigDecimal maxValue,
            BigDecimal step,
            Integer precision,
            String inputType,
            List<OptionDto> options,
            String description,
            boolean editable,
            String source,
            String status,
            String missingReason,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record DerivedSignalDto(
            String signalCode,
            String displayName,
            BigDecimal value,
            String unit,
            String formula,
            List<String> sourceSignalCodes,
            String status,
            String missingReason,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record MetricMappingDto(
            String metricCode,
            String metricName,
            String signalCode,
            String signalRole,
            BigDecimal signalValue,
            BigDecimal metricValue,
            BigDecimal baselineMetricValue,
            BigDecimal rawDelta,
            String formula,
            String formulaDescription,
            List<String> sourceSignalCodes,
            String status,
            String missingReason,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record SensitivityDto(
            String signalCode,
            String displayName,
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
    public record RecommendationDto(
            String priority,
            String signalCode,
            String metricCode,
            BigDecimal currentValue,
            BigDecimal targetValue,
            BigDecimal expectedScoreDelta,
            String message,
            String reason
    ) {
    }

    @Builder
    public record OptionDto(
            String value,
            String label
    ) {
    }
}
