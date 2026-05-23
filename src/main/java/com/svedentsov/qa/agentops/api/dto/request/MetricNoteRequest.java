package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record MetricNoteRequest(
        UUID projectId,
        String metricCode,
        UUID runId,
        UUID scorecardId,
        String noteType,
        String body,
        String status,
        String createdBy,
        String updatedBy
) {
}
