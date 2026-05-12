package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record DomainProfileEnvironmentOverrideRequest(
        UUID ruleId,
        String ruleKind,
        String environment,
        BigDecimal weightPercent,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        Boolean hardGate,
        String gateMode,
        String hardGateAction,
        String severity,
        String escalationTarget,
        String escalationPolicy,
        Integer escalationSlaMinutes,
        String updatedBy
) {
}
