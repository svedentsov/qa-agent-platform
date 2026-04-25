package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record ScoringMetricRule(
        UUID ruleId,
        UUID metricId,
        UUID groupId,
        String metricCode,
        String metricName,
        String groupCode,
        String groupName,
        String unit,
        MetricDirection direction,
        BigDecimal weightPercent,
        BigDecimal minValue,
        BigDecimal targetValue,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        String aggregation,
        boolean hardGate,
        int sortOrder
) {
}
