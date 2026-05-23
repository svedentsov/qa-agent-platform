package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record MetricNoteResponse(
        UUID id,
        UUID projectId,
        String metricCode,
        UUID runId,
        UUID scorecardId,
        String noteType,
        String body,
        String status,
        String createdBy,
        String updatedBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
