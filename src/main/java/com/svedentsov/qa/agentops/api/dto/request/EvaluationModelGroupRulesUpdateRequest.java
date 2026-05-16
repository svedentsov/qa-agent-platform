package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelGroupRulesUpdateRequest(
        List<GroupRuleRequest> groupRules,
        String updatedBy
) {

    @Builder
    public record GroupRuleRequest(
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
            int sortOrder
    ) {
    }
}
