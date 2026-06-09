package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ArtifactDecompositionBatchRunDto(
        UUID id,
        UUID batchId,
        UUID templateId,
        String templateKey,
        String templateName,
        String artifactType,
        Integer ordinal,
        UUID runId,
        String status,
        String errorMessage,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
