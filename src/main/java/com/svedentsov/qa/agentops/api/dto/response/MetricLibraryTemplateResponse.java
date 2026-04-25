package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record MetricLibraryTemplateResponse(
        UUID id,
        String code,
        String name,
        String description,
        String status,
        String version,
        boolean recommended,
        List<String> supportedAgentTypes,
        Map<String, Object> templateConfig,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
