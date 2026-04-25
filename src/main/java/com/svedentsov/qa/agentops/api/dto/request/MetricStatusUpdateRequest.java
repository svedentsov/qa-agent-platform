package com.svedentsov.qa.agentops.api.dto.request;

public record MetricStatusUpdateRequest(
        String status,
        String changedBy
) {
}
