package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;

public record ArtifactAgentFeatureFlagDto(
        String key,
        Boolean enabled,
        String description,
        Map<String, Object> metadata,
        OffsetDateTime updatedAt
) {
}
