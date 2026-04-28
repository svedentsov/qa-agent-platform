package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record SourceHealthResponse(
        SourceHealthSummaryDto summary,
        List<SourceHealthKpiDto> kpis,
        SourceHealthFiltersDto filters,
        List<SourceHealthRowDto> sources,
        List<SignalQualityEventDto> events,
        List<SourceImpactDto> impactAnalysis,
        ConfidenceImpactDto confidenceImpact,
        List<MetricUnderThreatDto> metricsUnderThreat,
        SelectedSourceImpactDto selectedSourceImpact,
        List<ProblemBreakdownDto> problemBreakdown
) {

    @Builder
    public record SourceHealthSummaryDto(
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment,
            OffsetDateTime updatedAt,
            int totalSources,
            int highRiskSources,
            long totalSignals,
            int openEvents,
            UUID selectedSourceId
    ) {
    }

    @Builder
    public record SourceHealthKpiDto(
            String code,
            String title,
            BigDecimal value,
            String unit,
            BigDecimal delta,
            String trend,
            String status,
            String description,
            List<KpiHistoryPointDto> history
    ) {
    }

    @Builder
    public record KpiHistoryPointDto(
            OffsetDateTime timestamp,
            BigDecimal value
    ) {
    }

    @Builder
    public record SourceHealthFiltersDto(
            List<String> environments,
            List<String> domains,
            List<String> riskLevels,
            List<SourceFilterDto> sources
    ) {
    }

    @Builder
    public record SourceFilterDto(
            UUID sourceId,
            String code,
            String name
    ) {
    }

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
            OffsetDateTime lastSyncAt,
            Long lastSyncAgeSeconds,
            Integer affectedMetricsCount,
            Integer openEventCount,
            Integer problemCount,
            List<String> domains,
            List<String> problemTypes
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
            String sourceName,
            String riskLevel,
            List<String> affectedMetricGroups,
            List<String> affectedMetrics,
            BigDecimal confidenceDropPercent,
            String verdictImpact
    ) {
    }

    @Builder
    public record ConfidenceImpactDto(
            BigDecimal currentConfidence,
            String confidenceLevel,
            BigDecimal sourceHealthScore,
            String explanation,
            List<NegativeSourceImpactDto> topNegativeSources
    ) {
    }

    @Builder
    public record NegativeSourceImpactDto(
            UUID sourceId,
            String sourceCode,
            String sourceName,
            String riskLevel,
            BigDecimal confidenceDropPercent,
            Integer affectedMetricsCount
    ) {
    }

    @Builder
    public record MetricUnderThreatDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            String riskLevel,
            List<NegativeSourceImpactDto> affectedSources,
            Integer sourceCount,
            String reason
    ) {
    }

    @Builder
    public record SelectedSourceImpactDto(
            UUID sourceId,
            String sourceCode,
            String sourceName,
            String riskLevel,
            String impactLevel,
            BigDecimal currentConfidence,
            BigDecimal degradedConfidence,
            BigDecimal confidenceDelta,
            List<String> affectedDomains,
            List<AffectedAgentDto> affectedAgents,
            List<MetricImpactDto> metricImpacts,
            List<SourceActionDto> recommendedActions,
            String explanation
    ) {
    }

    @Builder
    public record MetricImpactDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal currentReliability,
            BigDecimal degradedReliability,
            BigDecimal confidenceDrop,
            String impactLevel,
            List<String> domains
    ) {
    }

    @Builder
    public record AffectedAgentDto(
            String agentName,
            String impactLevel,
            String reason,
            boolean inferred
    ) {
    }

    @Builder
    public record SourceActionDto(
            String code,
            String label,
            String type,
            String priority,
            String target,
            String description
    ) {
    }

    @Builder
    public record ProblemBreakdownDto(
            String type,
            String severity,
            long count
    ) {
    }
}
