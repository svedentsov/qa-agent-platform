package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelGroupRuleResponse(
        UUID id,
        UUID modelVersionId,
        UUID groupId,
        String groupCode,
        String groupName,
        String groupDescription,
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
        String severity,
        String escalationTarget,
        String escalationPolicy,
        Integer escalationSlaMinutes,
        boolean included,
        int sortOrder
) {
}
