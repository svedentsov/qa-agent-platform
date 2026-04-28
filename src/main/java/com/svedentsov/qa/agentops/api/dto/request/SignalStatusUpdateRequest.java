package com.svedentsov.qa.agentops.api.dto.request;

public record SignalStatusUpdateRequest(
        String status,
        String changedBy
) {
}
