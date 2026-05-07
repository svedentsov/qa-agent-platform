package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record WhatIfScenarioResponse(
        UUID id,
        UUID modelVersionId,
        UUID projectId,
        String agentName,
        String agentLevel,
        UUID sourceRunId,
        String name,
        BigDecimal totalScore,
        String verdict,
        String createdBy,
        OffsetDateTime createdAt,
        Map<String, Object> request,
        Map<String, Object> responseSummary
) {
}
