package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelRuleResponse(
        UUID id,
        UUID modelVersionId,
        UUID metricId,
        UUID groupId,
        String metricCode,
        String metricName,
        String metricDescription,
        String metricUnit,
        String metricDirection,
        String groupCode,
        String groupName,
        String groupColor,
        String groupIcon,
        String defaultAggregation,
        String sourceType,
        String normalization,
        BigDecimal weightPercent,
        BigDecimal minValue,
        BigDecimal targetValue,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        String aggregation,
        List<String> scenarioTypes,
        String impactMode,
        BigDecimal impactWeightFactor,
        boolean normalizationEnabled,
        String normalizationOverride,
        boolean hardGate,
        String gateMode,
        String hardGateAction,
        String severity,
        String escalationTarget,
        String escalationPolicy,
        Integer escalationSlaMinutes,
        boolean included,
        boolean required,
        String requiredReason,
        int sortOrder
) {
}
