package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record DomainProfilesWorkspaceResponse(
        List<DomainDto> domains,
        List<ProfileDto> profiles,
        List<String> environments,
        UUID selectedProfileId,
        String selectedDomainCode,
        String selectedEnvironment,
        ProfileMatrixDto matrix,
        ProfileInspectorDto inspector,
        Map<String, Object> preview
) {

    @Builder
    public record DomainDto(
            UUID id,
            String code,
            String name,
            String description,
            String parentCode,
            int sortOrder,
            int profileCount,
            int conflictCount
    ) {
    }

    @Builder
    public record ProfileDto(
            UUID id,
            UUID projectId,
            String name,
            String description,
            String status,
            String profileCode,
            String domainCode,
            UUID inheritsFromModelId,
            String inheritsFromName,
            boolean baseProfile,
            boolean starred,
            int overrideCount,
            int conflictCount,
            UUID draftVersionId,
            UUID publishedVersionId,
            UUID selectedVersionId,
            List<String> supportedAgentTypes,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record ProfileMatrixDto(
            UUID modelVersionId,
            String version,
            String status,
            List<GroupRowDto> groups,
            TotalsDto totals,
            List<ConflictDto> conflicts
    ) {
    }

    @Builder
    public record GroupRowDto(
            EvaluationModelGroupRuleResponse rule,
            String origin,
            boolean overridden,
            boolean conflict,
            EnvironmentOverrideDto environmentOverride,
            List<MetricRowDto> metrics
    ) {
    }

    @Builder
    public record MetricRowDto(
            EvaluationModelRuleResponse rule,
            String origin,
            boolean overridden,
            boolean conflict,
            boolean domainMismatch,
            List<MetricDomainDto> catalogDomains,
            String escalationTarget,
            String escalationPolicy,
            Integer escalationSlaMinutes,
            EnvironmentOverrideDto environmentOverride
    ) {
    }

    @Builder
    public record MetricDomainDto(
            String code,
            String name
    ) {
    }

    @Builder
    public record EnvironmentOverrideDto(
            UUID id,
            String environment,
            BigDecimal weightPercent,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            Boolean hardGate,
            String gateMode,
            String hardGateAction,
            String severity,
            String escalationTarget,
            String escalationPolicy,
            Integer escalationSlaMinutes,
            String updatedBy,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record TotalsDto(
            BigDecimal includedGroupWeight,
            BigDecimal includedMetricWeight,
            int groupCount,
            int metricCount,
            int overriddenCount,
            int conflictCount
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
    public record ProfileInspectorDto(
            ProfileDto profile,
            List<SupportedAgentTypeDto> supportedAgentTypes,
            List<ConflictDto> conflicts,
            List<EnvironmentOverrideDto> environmentOverrides,
            List<String> auditHighlights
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
}
