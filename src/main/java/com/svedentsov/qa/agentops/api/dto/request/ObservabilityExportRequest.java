package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.Instant;
import java.util.UUID;

@Builder
public record ObservabilityExportRequest(
        Instant start,
        Instant end,
        Instant compareStart,
        Instant compareEnd,
        String granularity,
        UUID projectId,
        String agentGroup,
        String model,
        String format
) {
}
