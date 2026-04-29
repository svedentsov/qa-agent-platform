package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record SignalQualityHistoryResponse(
        UUID checkId,
        UUID runId,
        String profileCode,
        String status,
        String metricCalculationStatus,
        int critical,
        int medium,
        int low,
        OffsetDateTime completedAt
) {
}
