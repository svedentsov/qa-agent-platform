package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record DomainManagementMatrixResponse(
        List<MetricGroupColumnDto> metricGroups,
        List<DomainRowDto> domains,
        String selectedDomainCode,
        UUID selectedProfileId,
        String selectedEnvironment,
        SelectedDomainDto selectedDomain,
        List<String> environments,
        DomainInspectorDto inspector,
        MatrixSummaryDto summary
) {

    @Builder
    public record MetricGroupColumnDto(
            UUID groupId,
            String groupCode,
            String groupName,
            String color,
            String icon,
            int metricCount
    ) {
    }

    @Builder
    public record DomainRowDto(
            UUID domainId,
            String domainCode,
            String domainName,
            String description,
            UUID profileId,
            String profileName,
            String profileStatus,
            UUID modelVersionId,
            int agentCount,
            int conflictCount,
            BigDecimal totalWeightPercent,
            List<DomainCellDto> cells
    ) {
    }

    @Builder
    public record DomainCellDto(
            UUID groupId,
            String groupCode,
            String status,
            String statusLabel,
            String statusReason,
            List<String> statusDetails,
            List<String> partialReasons,
            BigDecimal weightPercent,
            int includedMetricCount,
            int totalMetricCount,
            boolean hardGate,
            List<String> conflictCodes,
            String tooltip
    ) {
    }

    @Builder
    public record DomainInspectorDto(
            DomainDto domain,
            ProfileDto profile,
            FormulaDto formula,
            ThresholdsDto thresholds,
            LatestScoreDto latestScore,
            List<HardGateDto> hardGates,
            List<AffectedAgentDto> affectedAgents,
            List<SupportedAgentTypeDto> supportedAgentTypes,
            List<EnvironmentOverrideDto> environmentOverrides,
            List<ConflictDto> conflicts,
            List<String> auditHighlights,
            boolean editable
    ) {
    }

    @Builder
    public record SelectedDomainDto(
            String domainCode,
            String domainName,
            UUID profileId,
            UUID modelVersionId,
            String environment,
            boolean editable
    ) {
    }

    @Builder
    public record DomainDto(
            UUID id,
            String code,
            String name,
            String description,
            int sortOrder,
            String status
    ) {
    }

    @Builder
    public record ProfileDto(
            UUID id,
            String name,
            String description,
            String status,
            String profileCode,
            UUID draftVersionId,
            UUID publishedVersionId,
            UUID selectedVersionId,
            int overrideCount,
            int conflictCount
    ) {
    }

    @Builder
    public record FormulaDto(
            String expression,
            String sourceExpression,
            String description,
            BigDecimal totalWeightPercent,
            boolean balanced
    ) {
    }

    @Builder
    public record ThresholdsDto(
            BigDecimal fail,
            BigDecimal warn,
            BigDecimal pass,
            BigDecimal target,
            BigDecimal excellent
    ) {
    }

    @Builder
    public record LatestScoreDto(
            UUID scorecardId,
            UUID runId,
            BigDecimal score,
            String verdict,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record HardGateDto(
            String scope,
            UUID ruleId,
            String code,
            String name,
            String groupCode,
            BigDecimal failThreshold,
            String gateMode,
            String hardGateAction,
            String severity,
            String status,
            BigDecimal actualValue,
            String thresholdLabel
    ) {
    }

    @Builder
    public record AffectedAgentDto(
            String name,
            String description,
            String level,
            String category,
            String status,
            UUID lastRunId,
            BigDecimal lastScore,
            String lastVerdict,
            OffsetDateTime lastCalculatedAt
    ) {
    }

    @Builder
    public record SupportedAgentTypeDto(
            String name,
            String description,
            String level,
            String category,
            List<String> tags,
            boolean supported
    ) {
    }

    @Builder
    public record EnvironmentOverrideDto(
            UUID id,
            String environment,
            UUID ruleId,
            String ruleKind,
            BigDecimal weightPercent,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            Boolean hardGate,
            String gateMode,
            String hardGateAction,
            String severity,
            String updatedBy,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record ConflictDto(
            String code,
            String severity,
            String title,
            String message,
            String ruleKind,
            UUID ruleId,
            String affectedEntityName,
            String suggestedFix
    ) {
    }

    @Builder
    public record MatrixSummaryDto(
            int domainCount,
            int groupCount,
            int assignedCount,
            int partialCount,
            int notAssignedCount,
            int conflictCount,
            int domainsWithConflictsCount,
            int partialDomainsCount,
            int domainsWithoutProfileCount
    ) {
    }
}
