package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactDto(
        UUID id,
        UUID runId,
        UUID templateId,
        String artifactType,
        String title,
        String status,
        Map<String, Object> payload,
        String renderedMarkdown,
        UUID targetKnowledgePageId,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
