package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioGenerationPresetResponse(
        UUID id,
        UUID projectId,
        String name,
        String description,
        Map<String, Object> settings,
        boolean defaultPreset,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
