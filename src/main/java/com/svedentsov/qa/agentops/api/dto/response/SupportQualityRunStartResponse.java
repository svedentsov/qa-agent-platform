package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.UUID;

@Builder
public record SupportQualityRunStartResponse(
        UUID runId,
        String status,
        UUID scorecardId
) {
}
