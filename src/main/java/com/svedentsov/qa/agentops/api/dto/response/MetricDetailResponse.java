package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record MetricDetailResponse(
        MetricDefinitionResponse metric,
        MetricGroupResponse group,
        List<MetricScenarioDto> scenarios,
        List<MetricExampleDto> examples,
        List<MetricSourceLinkDto> sources,
        List<MetricDomainLinkDto> domains,
        List<MetricProfileLinkDto> profiles,
        List<MetricThresholdProfileDto> thresholdProfiles,
        List<MetricEffectiveThresholdDto> effectiveThresholds,
        MetricLatestResultDto latestResult,
        List<MetricTrendPointDto> trend,
        List<MetricRelatedRunDto> relatedRuns,
        MetricUsageDto usage,
        List<MetricChangeHistoryDto> changeHistory,
        List<AgentOpsAuditEventResponse> auditHistory
) {

    @Builder
    public record MetricScenarioDto(
            UUID id,
            String code,
            String name,
            String description,
            Map<String, Object> inputExample,
            Map<String, Object> expectedOutput,
            BigDecimal sampleScore,
            BigDecimal observedScore,
            String source,
            OffsetDateTime observedAt,
            int sortOrder
    ) {
    }

    @Builder
    public record MetricExampleDto(
            String id,
            String name,
            Object request,
            Object expectedAnswer,
            Object agentAnswer,
            BigDecimal score,
            String status,
            String source,
            OffsetDateTime observedAt,
            Map<String, Object> metadata
    ) {
    }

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

    @Builder
    public record MetricEffectiveThresholdDto(
            String profileCode,
            BigDecimal passThreshold,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            boolean hardGate,
            String normalization,
            String source
    ) {
    }

    @Builder
    public record MetricRelatedRunDto(
            UUID runId,
            UUID scorecardId,
            UUID metricResultId,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String profile,
            String environment,
            String modelName,
            BigDecimal metricValue,
            BigDecimal normalizedScore,
            String status,
            String verdict,
            Long durationMs,
            BigDecimal costUsd,
            Integer totalTokens,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record MetricUsageDto(
            long evaluationModelCount,
            long modelVersionCount,
            long publishedModelVersionCount,
            long scorecardCount,
            long metricResultCount,
            int sourceCount,
            int domainCount,
            int profileCount,
            int thresholdProfileCount,
            int scenarioCount,
            boolean usedInPublishedModel,
            boolean hasHardGate,
            boolean hasRecentFailures
    ) {
    }

    @Builder
    public record MetricChangeHistoryDto(
            UUID id,
            String action,
            String actor,
            List<String> changedFields,
            Map<String, Object> details,
            OffsetDateTime createdAt
    ) {
    }
}
