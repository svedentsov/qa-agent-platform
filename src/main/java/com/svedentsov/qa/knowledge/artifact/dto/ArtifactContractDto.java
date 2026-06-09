package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactContractDto(
        UUID id,
        String artifactType,
        String schemaVersion,
        Map<String, Object> jsonSchema,
        String renderTemplate,
        Object examples,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
