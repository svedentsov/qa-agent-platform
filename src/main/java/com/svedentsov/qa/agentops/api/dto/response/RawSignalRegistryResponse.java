package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RawSignalRegistryResponse(
        List<RawSignalSummaryDto> items,
        List<SourceFacetDto> sources,
        CountsDto counts,
        FacetsDto facets,
        PageMetaDto pageMeta
) {

    @Builder
    public record RawSignalDetailResponse(
            RawSignalSummaryDto signal,
            SourceDto source,
            List<MetricUsageDto> metrics,
            List<Map<String, Object>> sampleValues,
            QualitySummaryDto quality,
            List<QualityWarningDto> warnings,
            List<SignalQualityEventDto> events,
            List<String> derivedSignals,
            List<String> sourceSignals,
            List<RelatedRunDto> relatedRuns,
            List<SignalHistoryEventDto> history
    ) {
    }

    @Builder
    public record RawSignalFiltersResponse(
            List<SourceFacetDto> sources,
            FacetsDto facets
    ) {
    }

    @Builder
    public record RawSignalSummaryDto(
            UUID id,
            String code,
            String displayName,
            String category,
            String signalType,
            String status,
            SourceDto source,
            String dataType,
            String unit,
            String frequency,
            boolean required,
            int derivedSignalCount,
            int sourceSignalCount,
            int usedInMetricsCount,
            List<String> domains,
            QualitySummaryDto quality,
            String formula,
            Map<String, Object> formulaConfig,
            String owner,
            String description,
            String changedBy,
            OffsetDateTime lastSeenAt
    ) {
    }

    @Builder
    public record SourceDto(
            UUID id,
            String code,
            String name,
            String sourceType,
            String owner,
            String schemaVersion
    ) {
    }

    @Builder
    public record SourceFacetDto(
            UUID id,
            String code,
            String name,
            String sourceType,
            long signalsCount
    ) {
    }

    @Builder
    public record MetricUsageDto(
            UUID metricId,
            String code,
            String name,
            String groupCode,
            String groupName,
            String role,
            BigDecimal confidence,
            String direction,
            String unit,
            String status,
            List<String> domains
    ) {
    }

    @Builder
    public record QualitySummaryDto(
            String status,
            String label,
            boolean hasWarnings,
            BigDecimal missingRate,
            Long freshnessSeconds,
            Long volume7d,
            Long volume24h,
            Long volume7dAvg,
            BigDecimal volumeDeltaPercent,
            BigDecimal duplicateRate,
            OffsetDateTime lastSeenAt
    ) {
    }

    @Builder
    public record QualityWarningDto(
            String severity,
            String title,
            String description,
            String metricImpact,
            OffsetDateTime detectedAt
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
            Map<String, Object> payload,
            OffsetDateTime detectedAt,
            OffsetDateTime resolvedAt
    ) {
    }

    @Builder
    public record RelatedRunDto(
            UUID runId,
            String runKey,
            String agentName,
            String status,
            String verdict,
            BigDecimal value,
            OffsetDateTime startedAt
    ) {
    }

    @Builder
    public record SignalHistoryEventDto(
            UUID id,
            String action,
            String actor,
            Map<String, Object> details,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record CountsDto(
            long all,
            long raw,
            long derived,
            long warning,
            long critical
    ) {
    }

    @Builder
    public record FacetsDto(
            List<FacetCountDto> categories,
            List<FacetCountDto> domains,
            List<FacetCountDto> qualityStatuses,
            List<FacetCountDto> signalTypes,
            List<FacetCountDto> statuses,
            List<FacetCountDto> owners,
            List<FacetCountDto> required,
            List<FacetCountDto> usedInMetrics,
            List<FacetCountDto> hasWarnings
    ) {
    }

    @Builder
    public record FacetCountDto(
            String value,
            long count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int returned,
            int total,
            boolean hasMore
    ) {
    }
}
