package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record SourceHealthResponse(
        List<SourceHealthRowDto> sources,
        List<SignalQualityEventDto> events,
        List<SourceImpactDto> impactAnalysis
) {

    @Builder
    public record SourceHealthRowDto(
            UUID sourceId,
            String code,
            String name,
            String sourceType,
            String owner,
            String schemaVersion,
            BigDecimal healthScore,
            String riskLevel,
            Long signalsCount,
            Integer metricsUsedCount,
            BigDecimal completenessPercent,
            BigDecimal freshnessP95Seconds,
            BigDecimal errorRatePercent,
            OffsetDateTime lastSyncAt
    ) {
    }

    @Builder
    public record SignalQualityEventDto(
            UUID id,
            UUID sourceId,
            String eventType,
            String severity,
            String title,
            String description,
            OffsetDateTime detectedAt,
            OffsetDateTime resolvedAt
    ) {
    }

    @Builder
    public record SourceImpactDto(
            UUID sourceId,
            String sourceCode,
            String riskLevel,
            List<String> affectedMetricGroups,
            List<String> affectedMetrics,
            BigDecimal confidenceDropPercent,
            String verdictImpact
    ) {
    }
}
