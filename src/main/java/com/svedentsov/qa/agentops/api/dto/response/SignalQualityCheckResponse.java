package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SignalQualityCheckResponse(
        UUID id,
        UUID runId,
        UUID scorecardId,
        String status,
        String agentName,
        String scenario,
        String domain,
        String profileCode,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        SeverityCountsDto severityCounts,
        String metricCalculationStatus,
        Map<String, Object> context,
        List<SignalQualityViolationResponse> violations
) {

    @Builder
    public record SeverityCountsDto(
            int critical,
            int medium,
            int low
    ) {
    }
}
