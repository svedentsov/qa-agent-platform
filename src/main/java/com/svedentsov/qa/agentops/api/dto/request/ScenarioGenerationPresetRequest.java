package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioGenerationPresetRequest(
        UUID projectId,
        String name,
        String description,
        Map<String, Object> settings,
        Boolean defaultPreset,
        String createdBy
) {
}
