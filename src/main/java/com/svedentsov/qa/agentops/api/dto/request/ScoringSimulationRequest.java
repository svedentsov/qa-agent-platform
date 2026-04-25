package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScoringSimulationRequest(
        UUID projectId,
        String agentName,
        String agentLevel,
        Map<String, BigDecimal> metricValues
) {
}
