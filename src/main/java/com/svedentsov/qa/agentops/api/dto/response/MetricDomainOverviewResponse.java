package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record MetricDomainOverviewResponse(
        List<MetricDomainRowDto> domains,
        String selectedDomainCode,
        MetricDomainInspectorDto inspector,
        MetricDomainSummaryDto summary,
        MetricDomainFiltersDto filters
) {

    @Builder
    public record MetricDomainRowDto(
            UUID domainId,
            String domainCode,
            String domainName,
            String description,
            String domainType,
            String domainTypeLabel,
            String parentDomainCode,
            String parentDomainName,
            int activeMetricCount,
            String scoringModelLabel,
            UUID selectedProfileId,
            UUID selectedVersionId,
            ThresholdBadgeSetDto thresholds,
            String verdictPolicyLabel,
            InheritanceSummaryDto inheritance,
            int overrideCount,
            int conflictCount,
            OffsetDateTime lastChangedAt,
            String status
    ) {
    }

    @Builder
    public record MetricDomainInspectorDto(
            MetricDomainRowDto domain,
            List<RelatedEvaluationProfileDto> relatedProfiles,
            List<DomainProfilesWorkspaceResponse.SupportedAgentTypeDto> supportedAgentTypes,
            List<MetricDomainGroupAssignmentDto> metricGroups,
            MetricDomainScoringModelDto scoringModel,
            List<HardGateDto> hardGates,
            List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts,
            List<DomainProfilesWorkspaceResponse.EnvironmentOverrideDto> environmentOverrides,
            List<MetricDomainHistoryEventDto> history,
            boolean editable
    ) {
    }

    @Builder
    public record RelatedEvaluationProfileDto(
            UUID id,
            UUID projectId,
            String name,
            String profileCode,
            String profileKind,
            String status,
            boolean baseProfile,
            boolean starred,
            int overrideCount,
            int conflictCount,
            UUID draftVersionId,
            UUID publishedVersionId,
            UUID selectedVersionId,
            String selectedVersionStatus,
            List<String> supportedAgentTypes,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record MetricDomainGroupAssignmentDto(
            UUID groupId,
            String groupCode,
            String groupName,
            String groupColor,
            String groupIcon,
            BigDecimal weightPercent,
            int metricCount,
            List<MetricDomainMetricDto> metrics
    ) {
    }

    @Builder
    public record MetricDomainMetricDto(
            UUID metricId,
            String metricCode,
            String metricName,
            BigDecimal weightPercent,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            boolean hardGate,
            String hardGateAction,
            String severity,
            boolean included
    ) {
    }

    @Builder
    public record MetricDomainScoringModelDto(
            UUID modelId,
            UUID modelVersionId,
            String version,
            String versionStatus,
            String formula,
            BigDecimal totalWeightPercent,
            String scoreScale,
            List<VerdictRangeDto> verdictRanges,
            EvaluationModelConfigurationResponse.ScoringSettingsDto scoringSettings,
            EvaluationModelConfigurationResponse.LatestSimulationDto latestSimulation,
            LatestScorecardDto latestScorecard
    ) {
    }

    @Builder
    public record LatestScorecardDto(
            UUID id,
            UUID runId,
            String agentName,
            String agentLevel,
            BigDecimal totalScore,
            String verdict,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record VerdictRangeDto(
            String verdict,
            BigDecimal minInclusive,
            BigDecimal maxExclusive,
            String rule
    ) {
    }

    @Builder
    public record ThresholdBadgeSetDto(
            BigDecimal excellent,
            BigDecimal target,
            BigDecimal pass,
            BigDecimal warn,
            BigDecimal fail
    ) {
    }

    @Builder
    public record InheritanceSummaryDto(
            boolean enabled,
            UUID parentProfileId,
            String parentProfileName,
            int inheritedCount,
            int localCount,
            int overriddenCount,
            BigDecimal inheritedPercent
    ) {
    }

    @Builder
    public record HardGateDto(
            UUID ruleId,
            String ruleKind,
            String name,
            String action,
            String severity,
            String gateMode,
            BigDecimal warnThreshold,
            BigDecimal failThreshold
    ) {
    }

    @Builder
    public record MetricDomainHistoryEventDto(
            UUID id,
            String entityType,
            UUID entityId,
            String action,
            String actor,
            String details,
            String label,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record MetricDomainSummaryDto(
            int totalDomains,
            int activeDomains,
            int draftDomains,
            int businessDomains,
            int technicalDomains,
            int internalDomains,
            int totalActiveMetrics,
            int totalConflicts
    ) {
    }

    @Builder
    public record MetricDomainFiltersDto(
            List<String> domainTypes,
            List<String> statuses,
            List<String> environments,
            List<String> profileKinds
    ) {
    }
}
