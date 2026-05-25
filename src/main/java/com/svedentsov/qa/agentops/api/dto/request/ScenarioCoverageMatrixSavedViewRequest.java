package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.Map;

@Builder
public record ScenarioCoverageMatrixSavedViewRequest(
        String name,
        String description,
        Map<String, Object> filters,
        List<String> visibleDimensions,
        String density,
        String colorMode,
        Boolean shared,
        String actor
) {
}
