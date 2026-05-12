package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScoringGroupRule(
        UUID ruleId,
        UUID groupId,
        String groupCode,
        String groupName,
        String groupColor,
        String groupIcon,
        BigDecimal weightPercent,
        BigDecimal minValue,
        BigDecimal targetValue,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        String aggregation,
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
