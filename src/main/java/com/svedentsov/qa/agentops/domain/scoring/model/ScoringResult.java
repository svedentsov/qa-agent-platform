package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScoringResult(
        UUID modelVersionId,
        BigDecimal totalScore,
        ScoreVerdict verdict,
        List<GroupScore> groupScores,
        List<MetricScore> metricScores,
        List<HardGateResult> hardGateResults
) {
}
