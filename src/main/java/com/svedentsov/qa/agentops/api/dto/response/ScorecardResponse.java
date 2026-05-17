package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScorecardResponse(
        UUID id,
        UUID modelVersionId,
        UUID projectId,
        String agentName,
        String agentLevel,
        UUID runId,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        BigDecimal totalScore,
        String verdict,
        Map<String, BigDecimal> groupScores,
        List<ScoringSimulationResponse.MetricScoreDto> metricScores,
        List<ScoringSimulationResponse.HardGateResultDto> hardGateResults,
        Map<String, Object> context,
        OffsetDateTime calculatedAt
) {
}
