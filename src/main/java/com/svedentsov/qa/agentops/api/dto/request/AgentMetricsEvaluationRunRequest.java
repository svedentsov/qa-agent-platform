package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Builder
public record AgentMetricsEvaluationRunRequest(
        UUID projectId,
        UUID modelVersionId,
        String packageCode,
        String environment,
        String agentLevel,
        String verdict,
        String agentName,
        Instant start,
        Instant end,
        String sortBy,
        String sortDirection,
        int limit,
        String language,
        String modelName,
        BigDecimal temperature,
        String createdBy
) {
}

