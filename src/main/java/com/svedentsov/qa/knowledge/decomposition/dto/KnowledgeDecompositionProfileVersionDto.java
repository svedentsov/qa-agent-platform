package com.svedentsov.qa.knowledge.decomposition.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionProfileVersionDto(
        UUID id,
        UUID profileId,
        Integer version,
        String status,
        Map<String, Object> config,
        String createdBy,
        OffsetDateTime createdAt
) {
}
