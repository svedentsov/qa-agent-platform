package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record ScenarioQualityPolicyUpdateRequest(
        String profileCode,
        BigDecimal scoreMin,
        BigDecimal scoreCriticalMin,
        BigDecimal coverageMin,
        Integer maxFailed30d,
        Integer failedWarningMin,
        Integer failedCriticalMin,
        Boolean requireApproval,
        Integer staleAfterDays,
        Integer reviewSlaHours,
        String comment,
        String actor
) {
}
