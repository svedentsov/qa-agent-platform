package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioCoverageMatrixSavedViewResponse(
        UUID id,
        String owner,
        String name,
        String description,
        Map<String, Object> filters,
        List<String> visibleDimensions,
        String density,
        String colorMode,
        boolean shared,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
