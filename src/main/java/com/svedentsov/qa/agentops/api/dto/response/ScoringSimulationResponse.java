package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScoringSimulationResponse(
        UUID modelVersionId,
        String modelVersion,
        BigDecimal totalScore,
        String verdict,
        List<MetricScoreDto> metricScores,
        List<HardGateResultDto> hardGateResults
) {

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
            BigDecimal contribution,
            String status,
            boolean hardGate,
            String reason
    ) {
    }

    @Builder
    public record HardGateResultDto(
            UUID metricId,
            String metricCode,
            String metricName,
            BigDecimal rawValue,
            BigDecimal failThreshold,
            boolean passed,
            String reason
    ) {
    }
}
