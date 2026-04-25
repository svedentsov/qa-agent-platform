package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Builder
public record MetricDetailResponse(
        MetricDefinitionResponse metric,
        MetricGroupResponse group,
        List<Map<String, Object>> scenarios,
        List<MetricSourceLinkDto> sources,
        List<MetricDomainLinkDto> domains,
        List<MetricProfileLinkDto> profiles,
        List<MetricThresholdProfileDto> thresholdProfiles,
        MetricLatestResultDto latestResult,
        List<MetricTrendPointDto> trend,
        List<AgentOpsAuditEventResponse> auditHistory
) {

    @Builder
    public record MetricLatestResultDto(
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal contribution,
            String status,
            boolean hardGate,
            String collectorType,
            BigDecimal sourceConfidence,
            String missingDataReason,
            Map<String, Object> provenance,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record MetricTrendPointDto(
            OffsetDateTime calculatedAt,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            String status
    ) {
    }

    @Builder
    public record MetricSourceLinkDto(
            String role,
            BigDecimal confidence,
            String sourceCode,
            String sourceName,
            String sourceType,
            String owner
    ) {
    }

    @Builder
    public record MetricDomainLinkDto(
            String code,
            String name
    ) {
    }

    @Builder
    public record MetricProfileLinkDto(
            String code,
            String name,
            BigDecimal weightHint,
            boolean hardGateHint
    ) {
    }

    @Builder
    public record MetricThresholdProfileDto(
            String profileCode,
            BigDecimal passThreshold,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            boolean hardGate,
            String normalization
    ) {
    }
}
