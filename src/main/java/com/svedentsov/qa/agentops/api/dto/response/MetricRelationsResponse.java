package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Builder
public record MetricRelationsResponse(
        HeaderMetaDto headerMeta,
        FiltersDto filters,
        List<MetricRelationNodeDto> nodes,
        List<MetricRelationEdgeDto> edges,
        List<MetricRelationMatrixRowDto> matrix,
        MetricRelationDetailsDto selectedRelation,
        List<MetricRelationRuleDto> rules,
        List<MetricRelationRecommendationDto> recommendations
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            UUID modelVersionId,
            String dataFreshness
    ) {
    }

    @Builder
    public record FiltersDto(
            String domain,
            String agentLevel,
            String relationType,
            String influenceType,
            boolean criticalOnly
    ) {
    }

    @Builder
    public record MetricRelationNodeDto(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            String groupColor,
            String direction,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal compareNormalizedScore,
            BigDecimal scoreDelta,
            String compareStatus,
            String status,
            boolean hardGate
    ) {
    }

    @Builder
    public record MetricRelationEdgeDto(
            UUID relationId,
            String sourceMetricCode,
            String sourceMetricName,
            String targetMetricCode,
            String targetMetricName,
            String relationType,
            String influenceType,
            BigDecimal strength,
            BigDecimal confidence,
            boolean critical,
            String conflictRisk
    ) {
    }

    @Builder
    public record MetricRelationMatrixRowDto(
            UUID relationId,
            String sourceMetricCode,
            String sourceMetricName,
            String targetMetricCode,
            String targetMetricName,
            String relationType,
            String influenceType,
            List<String> sharedSignals,
            String conflictRisk,
            String aggregationImpact,
            BigDecimal strength,
            boolean critical
    ) {
    }

    @Builder
    public record MetricRelationDetailsDto(
            UUID relationId,
            MetricRelationNodeDto source,
            MetricRelationNodeDto target,
            String relationType,
            String influenceType,
            BigDecimal strength,
            BigDecimal confidence,
            boolean critical,
            String conflictRisk,
            List<String> sharedSignals,
            String aggregationImpact,
            String explanation,
            List<String> whyItMatters,
            List<String> recommendations,
            List<AggregateImpactDto> aggregateImpacts
    ) {
    }

    @Builder
    public record AggregateImpactDto(
            String metricCode,
            String metricName,
            String impact,
            String tone
    ) {
    }

    @Builder
    public record MetricRelationRuleDto(
            String code,
            String title,
            String severity,
            String condition,
            boolean active,
            String description,
            List<String> metricCodes
    ) {
    }

    @Builder
    public record MetricRelationRecommendationDto(
            String title,
            String description,
            String priority,
            String source,
            List<String> metricCodes
    ) {
    }
}
