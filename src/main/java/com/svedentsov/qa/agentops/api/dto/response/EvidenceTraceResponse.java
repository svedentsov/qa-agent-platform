package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvidenceTraceResponse(
        HeaderDto header,
        List<NavigationTabDto> tabs,
        GraphDto graph,
        ObjectGraphDto objectGraph,
        SelectedMetricDto selectedMetric,
        List<RelatedObjectDto> relatedObjects,
        InspectorPanelDto inspector,
        AuditStatusDto auditStatus,
        QualityMetricsDto qualityMetrics,
        List<ReviewHistoryDto> reviewHistory,
        List<DeepLinkDto> deepLinks,
        DataHealthDto dataHealth,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderDto(
            UUID runId,
            String displayEvaluationId,
            String displayRunId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String scenario,
            String scenarioVersion,
            String modelName,
            String environment,
            String status,
            String verdict,
            BigDecimal score,
            BigDecimal scorePercent,
            BigDecimal confidence,
            OffsetDateTime startedAt,
            OffsetDateTime calculatedAt,
            Long durationMs,
            String initiator
    ) {
    }

    @Builder
    public record NavigationTabDto(
            String code,
            String label,
            int count,
            boolean active
    ) {
    }

    @Builder
    public record GraphDto(
            List<GraphStageDto> stages,
            List<GraphEdgeDto> edges,
            String detailLevel,
            boolean linkedOnly
    ) {
    }

    @Builder
    public record GraphStageDto(
            String code,
            String label,
            String description,
            int count,
            String tone,
            String icon,
            String filterRelationStatus,
            String filterObjectType,
            List<String> examples
    ) {
    }

    @Builder
    public record GraphEdgeDto(
            String from,
            String to,
            String label,
            int count
    ) {
    }

    @Builder
    public record ObjectGraphDto(
            List<ObjectGraphColumnDto> columns,
            List<ObjectGraphNodeDto> nodes,
            List<ObjectGraphEdgeDto> edges,
            List<String> selectedPathNodeIds,
            List<String> selectedPathEdgeIds,
            ObjectGraphViewportDto viewport
    ) {
    }

    @Builder
    public record ObjectGraphColumnDto(
            String code,
            String label,
            int count,
            int visibleCount
    ) {
    }

    @Builder
    public record ObjectGraphNodeDto(
            String id,
            String objectRef,
            String objectType,
            String label,
            String subtitle,
            String column,
            String status,
            BigDecimal coveragePercent,
            BigDecimal confidence,
            boolean synthetic,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record ObjectGraphEdgeDto(
            String id,
            String sourceNodeId,
            String targetNodeId,
            UUID linkId,
            String relationType,
            String relationStatus,
            String label,
            BigDecimal coveragePercent,
            boolean required,
            boolean verified,
            String impact,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record ObjectGraphViewportDto(
            String layout,
            int maxVisiblePerColumn,
            boolean truncated
    ) {
    }

    @Builder
    public record SelectedMetricDto(
            String metricCode,
            String metricName,
            String description,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal scorePercent,
            BigDecimal weightPercent,
            BigDecimal contribution,
            BigDecimal confidence,
            String status,
            String statusLabel,
            String formula,
            FormulaBreakdownDto formulaBreakdown,
            List<CalculationSourceDto> calculationSources,
            List<RelationCoverageDto> relationCoverage,
            List<ProblemLinkDto> problemLinks,
            int supportedCount,
            int requiredCount,
            int missingCount,
            int ambiguousCount,
            List<EvidenceSummaryDto> supportedEvidence,
            List<EvidenceSummaryDto> missingLinks,
            List<EvidenceSummaryDto> ambiguities
    ) {
    }

    @Builder
    public record FormulaBreakdownDto(
            String expression,
            BigDecimal numerator,
            BigDecimal denominator,
            BigDecimal resultPercent,
            String explanation,
            String source,
            String sourceLabel
    ) {
    }

    @Builder
    public record CalculationSourceDto(
            String code,
            String label,
            String source,
            String sourceLabel,
            String value,
            String confidence
    ) {
    }

    @Builder
    public record RelationCoverageDto(
            String relationType,
            String label,
            int total,
            int supports,
            int partial,
            int missing,
            BigDecimal coveragePercent,
            String status
    ) {
    }

    @Builder
    public record ProblemLinkDto(
            UUID linkId,
            String sourceRef,
            String targetRef,
            String relationType,
            String relationStatus,
            String impact,
            BigDecimal coveragePercent,
            String reason,
            String missingReason,
            String suggestedAction
    ) {
    }

    @Builder
    public record RelatedObjectDto(
            UUID linkId,
            String objectId,
            String objectLabel,
            String objectSubtitle,
            String objectType,
            String source,
            String metricCode,
            String metricName,
            String signalCode,
            String relationType,
            String relationStatus,
            String relationLabel,
            String evidenceSource,
            String evidenceSourceLabel,
            BigDecimal coveragePercent,
            boolean required,
            boolean verified,
            String reviewerId,
            String reviewerNote,
            String reviewerReason,
            String missingReason,
            String owner,
            OffsetDateTime lastUpdated,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record EvidenceSummaryDto(
            UUID linkId,
            String objectId,
            String label,
            String subtitle,
            String objectType,
            String relationStatus,
            String relationLabel,
            BigDecimal coveragePercent,
            boolean verified,
            String metricCode,
            String missingReason,
            OffsetDateTime lastUpdated
    ) {
    }

    @Builder
    public record InspectorPanelDto(
            String selectedTab,
            List<EvidenceSummaryDto> evidence,
            List<EvidenceSummaryDto> missing,
            List<EvidenceSummaryDto> ambiguous,
            List<ActionDto> actions
    ) {
    }

    @Builder
    public record ActionDto(
            String code,
            String label,
            String tone,
            boolean enabled
    ) {
    }

    @Builder
    public record AuditStatusDto(
            String status,
            String label,
            OffsetDateTime lastReviewedAt,
            String reviewerId,
            String reviewerName,
            String comment,
            BigDecimal reviewCoveragePercent,
            boolean reviewerInputAvailable
    ) {
    }

    @Builder
    public record QualityMetricsDto(
            int totalLinks,
            int storedLinkCount,
            int computedLinkCount,
            int issueCount,
            int unresolvedIssueCount,
            int verifiedCount,
            BigDecimal reviewCoveragePercent,
            BigDecimal averageCoveragePercent,
            BigDecimal missingRatePercent,
            OffsetDateTime lastReviewedAt
    ) {
    }

    @Builder
    public record ReviewHistoryDto(
            UUID eventId,
            UUID linkId,
            String objectRef,
            String metricCode,
            String previousStatus,
            String newStatus,
            String previousReviewerNote,
            String newReviewerNote,
            String actor,
            String reason,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record DeepLinkDto(
            String code,
            String label,
            String path,
            String description
    ) {
    }

    @Builder
    public record DataHealthDto(
            String status,
            String label,
            int totalLinks,
            int storedLinks,
            int graphNodeCount,
            int graphEdgeCount,
            int orphanLinkCount,
            int linksWithoutMetricCount,
            int linksWithoutObjectRefCount,
            int linksWithoutSourceRefCount,
            int linksWithoutTargetRefCount,
            int staleLinkCount,
            List<DataHealthIssueDto> issues
    ) {
    }

    @Builder
    public record DataHealthIssueDto(
            String code,
            String label,
            String severity,
            int count,
            String suggestedAction
    ) {
    }

    @Builder
    public record PageMetaDto(
            OffsetDateTime generatedAt,
            String selectedMetricCode,
            String selectedEvidenceId,
            String relationStatus,
            String objectType,
            String query,
            int offset,
            int limit,
            int returned,
            int total,
            int supportedCount,
            int partialCount,
            int missingCount,
            int ambiguousCount,
            int unverifiedCount,
            int artifactCount,
            int metricCount,
            int traceEventCount,
            int storedLinkCount,
            int computedLinkCount,
            int issueCount,
            int unresolvedIssueCount,
            BigDecimal reviewCoveragePercent,
            BigDecimal averageCoveragePercent,
            boolean serverFiltered
    ) {
    }
}
