package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelRulesUpdateRequest(
        List<MetricRuleRequest> rules,
        String updatedBy
) {

    @Builder
    public record MetricRuleRequest(
            UUID metricId,
            UUID groupId,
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
            Boolean included,
            Boolean required,
            String requiredReason,
            int sortOrder
    ) {
    }
}
