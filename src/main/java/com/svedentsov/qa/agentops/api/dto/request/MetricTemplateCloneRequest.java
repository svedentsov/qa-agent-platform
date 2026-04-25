package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record MetricTemplateCloneRequest(
        String code,
        String name,
        String description,
        String createdBy
) {
}
