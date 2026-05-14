package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record NormalizationWorkbenchSimulationResponse(
        UUID modelVersionId,
        BigDecimal totalScore,
        BigDecimal totalScoreRatio,
        String verdict,
        String title,
        String message,
        Map<String, MetricSimulationDto> metrics,
        List<ScoringSimulationResponse.HardGateResultDto> hardGateResults,
        ScoringSimulationResponse.SimulationSummaryDto summary,
        ScoringSimulationResponse.DecisionSummaryDto decisionSummary,
        ScoringSimulationResponse.FormulaExplanationDto formulaExplanation
) {

    @Builder
    public record MetricSimulationDto(
            UUID metricId,
            String metricCode,
            String metricName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal normalizedScoreRatio,
            BigDecimal weightPercent,
            BigDecimal effectiveWeightPercent,
            BigDecimal contribution,
            String status,
            String reason,
            boolean hardGate
    ) {
    }
}
