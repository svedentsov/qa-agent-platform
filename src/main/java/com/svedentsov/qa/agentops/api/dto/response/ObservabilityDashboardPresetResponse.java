package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record ObservabilityDashboardPresetResponse(
        UUID id,
        String name,
        Map<String, Object> filterConfig,
        Map<String, Object> layoutConfig,
        boolean isDefault,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
