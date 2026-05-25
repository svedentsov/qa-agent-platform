package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.Map;

@Builder
public record ScenarioLibrarySavedViewRequest(
        String name,
        String description,
        Map<String, Object> filters,
        Boolean shared,
        String actor
) {
}
