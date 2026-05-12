package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record HardGateResult(
        UUID metricId,
        String metricCode,
        String metricName,
        UUID groupId,
        String groupCode,
        String groupName,
        String scope,
        BigDecimal rawValue,
        BigDecimal failThreshold,
        boolean passed,
        String gateMode,
        String hardGateAction,
        String operator,
        String thresholdLabel,
        BigDecimal actualValue,
        String status,
        String statusLabel,
        String reason
) {
}
