package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record MetricScore(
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
        MetricScoreStatus status,
        String impactMode,
        List<String> scenarioTypes,
        boolean normalizationApplied,
        boolean hardGate,
        String reason
) {
}
