package com.svedentsov.qa.agentops.domain.metrics.readmodel;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record AgentRunReadModel(
        UUID id,
        String agentName,
        String agentLevel,
        String status,
        Long durationMs,
        OffsetDateTime startedAt,
        String modelName,
        Double costUsd,
        Integer totalTokens,
        Integer inputTokens,
        Integer outputTokens,
        Integer retryCount,
        String verdict,
        Double baselineCostDeltaPercent
) {
}
