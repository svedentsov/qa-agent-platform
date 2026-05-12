package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelGroupRulesBulkUpdateRequest(
        List<UUID> groupIds,
        Boolean included,
        Boolean hardGate,
        String aggregation,
        List<String> scenarioTypes,
        String impactMode,
        BigDecimal impactWeightFactor,
        Boolean normalizationEnabled,
        String normalizationOverride,
        String hardGateAction,
        String severity,
        BigDecimal weightPercent,
        String updatedBy
) {
}
