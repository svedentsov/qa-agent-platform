package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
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
        String normalization,
        List<String> scenarioTypes,
        String impactMode,
        BigDecimal impactWeightFactor,
        Boolean normalizationEnabled,
        String normalizationOverride,
        boolean hardGate,
        String gateMode,
        String hardGateAction,
        int sortOrder
) {
}
