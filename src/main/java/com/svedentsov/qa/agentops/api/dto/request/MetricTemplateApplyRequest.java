package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record MetricTemplateApplyRequest(
        UUID projectId,
        String modelName,
        String createdBy,
        boolean publish
) {
}
