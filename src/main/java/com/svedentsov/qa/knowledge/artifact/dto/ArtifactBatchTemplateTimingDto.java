package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ArtifactBatchTemplateTimingDto(
        UUID runId,
        String templateKey,
        String templateName,
        String artifactType,
        String status,
        OffsetDateTime queuedAt,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        Long queuedSeconds,
        Long durationSeconds,
        Boolean running
) {
}
