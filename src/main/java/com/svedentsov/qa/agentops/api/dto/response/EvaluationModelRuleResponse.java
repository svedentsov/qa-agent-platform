package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record EvaluationModelRuleResponse(
        UUID id,
        UUID modelVersionId,
        UUID metricId,
        UUID groupId,
        BigDecimal weightPercent,
        BigDecimal minValue,
        BigDecimal targetValue,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        String aggregation,
        boolean hardGate,
        boolean included,
        int sortOrder
) {
}
