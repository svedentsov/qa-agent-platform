package com.svedentsov.qa.knowledge.decomposition.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record KnowledgeDecompositionProfileDto(
        UUID id,
        String name,
        String description,
        String domain,
        String status,
        UUID publishedVersionId,
        KnowledgeDecompositionProfileVersionDto publishedVersion,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
