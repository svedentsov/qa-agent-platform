package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record EvaluationModelSummaryResponse(
        UUID id,
        UUID projectId,
        String name,
        String description,
        String status,
        UUID draftVersionId,
        UUID publishedVersionId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
