package com.svedentsov.qa.agentops.api.dto.request;

public record MetricGroupStatusUpdateRequest(
        Boolean active,
        String changedBy
) {
}
