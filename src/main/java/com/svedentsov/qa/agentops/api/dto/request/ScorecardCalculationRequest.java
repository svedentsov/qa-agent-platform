package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScorecardCalculationRequest(
        UUID projectId,
        String agentName,
        String agentLevel,
        UUID runId,
        Instant periodStart,
        Instant periodEnd,
        Map<String, BigDecimal> metricValues,
        Boolean collectMissingValues
) {
}
