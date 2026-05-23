package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record RunMonitoringActionResponse(
        UUID runId,
        String action,
        String status,
        String statusLabel,
        String message,
        OffsetDateTime recordedAt
) {
}
