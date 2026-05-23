package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunToScenarioDraftResponse(
        UUID sourceRunId,
        UUID scorecardId,
        ScenarioBuilderDraftResponse draft,
        SourceRunSnapshotDto sourceRun,
        List<MetricSnapshotDto> failedMetrics,
        int traceEventCount,
        Map<String, Object> promotionContext,
        OffsetDateTime createdAt
) {

    @Builder
    public record SourceRunSnapshotDto(
            UUID runId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String status,
            String modelName,
            String verdict,
            BigDecimal totalScore,
            Long durationMs,
            Integer totalTokens,
            BigDecimal costUsd,
            OffsetDateTime startedAt
    ) {
    }

    @Builder
    public record MetricSnapshotDto(
            String code,
            String status,
            BigDecimal score,
            boolean hardGate,
            String reason
    ) {
    }
}
