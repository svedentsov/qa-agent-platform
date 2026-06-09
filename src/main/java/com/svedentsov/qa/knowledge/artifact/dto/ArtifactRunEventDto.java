package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactRunEventDto(
        UUID id,
        UUID runId,
        String stage,
        String status,
        String message,
        Map<String, Object> payload,
        OffsetDateTime createdAt
) {
}
