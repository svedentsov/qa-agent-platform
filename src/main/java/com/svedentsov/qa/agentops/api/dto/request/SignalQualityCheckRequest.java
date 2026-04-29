package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record SignalQualityCheckRequest(
        String profileCode,
        UUID modelVersionId,
        UUID projectId,
        String agentName,
        String agentLevel,
        String createdBy
) {
}
