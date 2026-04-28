package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SignalMetricMappingResponse(
        List<SignalMetricMappingRowDto> items,
        SignalMetricMappingFiltersDto filters,
        SelectedSignalMetricChainDto selectedChain,
        PageMetaDto pageMeta,
        SummaryDto summary
) {

    @Builder
    public record SignalMetricMappingRowDto(
            String mappingId,
            List<SignalNodeDto> rawSignals,
            TransformationDto transformation,
            SignalNodeDto derivedSignal,
            String formula,
            MetricNodeDto finalMetric,
            MetricGroupDto metricGroup,
            BigDecimal weight,
            List<String> domains,
            HardGateImpactDto hardGateImpact,
            String status
    ) {
    }

    @Builder
    public record SignalNodeDto(
            UUID id,
            String code,
            String displayName,
            String signalType,
            String dataType,
            String unit,
            String status
    ) {
    }

    @Builder
    public record TransformationDto(
            String type,
            String label,
            String operator,
            List<String> inputCodes
    ) {
    }

    @Builder
    public record MetricNodeDto(
            UUID id,
            String code,
            String name,
            String description,
            String unit,
            String direction,
            String status
    ) {
    }

    @Builder
    public record MetricGroupDto(
            UUID id,
            String code,
            String name,
            String color,
            String icon
    ) {
    }

    @Builder
    public record HardGateImpactDto(
            String level,
            String label,
            boolean hardGate,
            Boolean passed,
            String effect,
            String reason
    ) {
    }

    @Builder
    public record SelectedSignalMetricChainDto(
            String mappingId,
            List<ChainStepDto> chain,
            String equation,
            RunExampleDto runExample,
            List<ThresholdBandDto> thresholdBands,
            ScoreImpactDto scoreImpact,
            String meaning,
            List<String> recommendations
    ) {
    }

    @Builder
    public record ChainStepDto(
            String type,
            String code,
            String label
    ) {
    }

    @Builder
    public record RunExampleDto(
            UUID runId,
            Map<String, BigDecimal> parameters,
            BigDecimal value,
            String unit,
            String missingReason,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record ThresholdBandDto(
            String code,
            String label,
            BigDecimal minInclusive,
            BigDecimal maxInclusive,
            String level,
            BigDecimal scoreImpactPercent,
            boolean hardGate,
            boolean matched
    ) {
    }

    @Builder
    public record ScoreImpactDto(
            BigDecimal weight,
            BigDecimal normalizedScore,
            BigDecimal contribution,
            BigDecimal maxContribution,
            BigDecimal contributionLoss,
            BigDecimal impactDelta,
            String status
    ) {
    }

    @Builder
    public record SignalMetricMappingFiltersDto(
            List<FacetCountDto> metricGroups,
            List<FacetCountDto> domains,
            List<FacetCountDto> statuses
    ) {
    }

    @Builder
    public record FacetCountDto(
            String value,
            String label,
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

    @Builder
    public record SummaryDto(
            long totalMappings,
            long activeMappings,
            long hardGateMappings,
            BigDecimal totalWeight
    ) {
    }
}
