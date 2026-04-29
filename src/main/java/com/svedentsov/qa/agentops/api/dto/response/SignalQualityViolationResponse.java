package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record SignalQualityViolationResponse(
        UUID id,
        UUID checkId,
        UUID ruleId,
        String ruleCode,
        String ruleName,
        String signalCode,
        String severity,
        String action,
        Object actualValue,
        Object expectedValue,
        String message,
        List<String> metricCodes,
        OffsetDateTime createdAt
) {
}
