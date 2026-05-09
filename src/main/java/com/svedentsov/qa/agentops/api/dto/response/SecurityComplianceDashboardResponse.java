package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SecurityComplianceDashboardResponse(
        HeaderMetaDto headerMeta,
        List<KpiDto> kpis,
        List<TrendSeriesDto> trendSeries,
        List<FrameworkScoreDto> frameworkScores,
        PolicyMatrixDto policyMatrix,
        List<BlockerDto> activeBlockers,
        List<FailedControlDto> failedControls,
        CheckStatusDto checkStatus,
        List<RecommendationDto> recommendations,
        List<AuditEvidenceDto> auditEvidence,
        DataQualityDto dataQuality
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            UUID projectId,
            UUID modelVersionId,
            Instant periodStart,
            Instant periodEnd,
            Instant compareStart,
            Instant compareEnd,
            String environment,
            String agentLevel,
            String agentName,
            String dataFreshness
    ) {
    }

    @Builder
    public record KpiDto(
            String key,
            String title,
            BigDecimal value,
            String formattedValue,
            String unit,
            BigDecimal delta,
            String formattedDelta,
            String deltaDirection,
            String severity,
            String status,
            String sourceMetricCode,
            String details,
            String drillDownPath
    ) {
    }

    @Builder
    public record TrendSeriesDto(
            String key,
            String title,
            String unit,
            String sourceMetricCode,
            List<TrendPointDto> points
    ) {
    }

    @Builder
    public record TrendPointDto(
            OffsetDateTime timestamp,
            BigDecimal value,
            String formattedValue,
            String status
    ) {
    }

    @Builder
    public record FrameworkScoreDto(
            String code,
            String name,
            BigDecimal score,
            String formattedScore,
            String status,
            int passedControls,
            int totalControls,
            List<String> topGaps
    ) {
    }

    @Builder
    public record PolicyMatrixDto(
            List<AgentTypeDto> agentTypes,
            List<PolicyRowDto> rows
    ) {
    }

    @Builder
    public record AgentTypeDto(
            String code,
            String name,
            int sortOrder
    ) {
    }

    @Builder
    public record PolicyRowDto(
            String controlCode,
            String policyName,
            String frameworkCode,
            String frameworkName,
            String severity,
            String applicability,
            List<PolicyCellDto> cells
    ) {
    }

    @Builder
    public record PolicyCellDto(
            String agentTypeCode,
            String status,
            String statusLabel,
            String applicability,
            long evidenceCount,
            String drillDownPath
    ) {
    }

    @Builder
    public record BlockerDto(
            String id,
            String title,
            String description,
            String severity,
            String source,
            String agentName,
            String agentLevel,
            String metricCode,
            String controlCode,
            OffsetDateTime detectedAt,
            String ageLabel,
            String drillDownPath
    ) {
    }

    @Builder
    public record FailedControlDto(
            String controlCode,
            String name,
            String frameworkCode,
            String severity,
            String status,
            BigDecimal score,
            String formattedScore,
            int affectedAgents,
            String drillDownPath
    ) {
    }

    @Builder
    public record CheckStatusDto(
            int total,
            int completed,
            int inProgress,
            int pendingAction,
            int overdue,
            List<CheckStatusSegmentDto> segments
    ) {
    }

    @Builder
    public record CheckStatusSegmentDto(
            String key,
            String label,
            int count,
            BigDecimal percent,
            String color
    ) {
    }

    @Builder
    public record RecommendationDto(
            UUID id,
            String title,
            String description,
            String priority,
            String status,
            String agentName,
            String metricCode,
            String controlCode,
            String drillDownPath
    ) {
    }

    @Builder
    public record AuditEvidenceDto(
            UUID id,
            String evidenceId,
            String controlCode,
            String controlName,
            String frameworkCode,
            String source,
            String period,
            OffsetDateTime collectedAt,
            boolean verified,
            String status,
            String uri,
            String drillDownPath
    ) {
    }

    @Builder
    public record DataQualityDto(
            String status,
            List<String> warnings,
            List<String> missingMetrics,
            Map<String, Object> details
    ) {
    }
}
