package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record RunMonitoringRecentRunsResponse(
        List<RecentRunDto> runs,
        OffsetDateTime generatedAt,
        String emptyReason
) {

    @Builder
    public record RecentRunDto(
            UUID runId,
            String title,
            String agentName,
            String modelName,
            String status,
            String statusLabel,
            String tone,
            boolean active,
            OffsetDateTime startedAt,
            Long durationMs,
            String verdict,
            BigDecimal costUsd,
            Integer totalTokens,
            String monitoringPath
    ) {
    }
}
