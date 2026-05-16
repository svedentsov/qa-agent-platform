package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvaluationProfileEditorWorkspaceResponse(
        List<ProfilePresetDto> presets,
        ProfileDraftDto draft,
        List<MetricEditorRowDto> metrics,
        List<GroupEditorRowDto> groups,
        List<ScenarioPackageDto> scenarioPackages,
        ConfigurationSummaryDto configurationSummary,
        ExpectedVerdictDto expectedVerdict,
        EvaluationModelValidationResponse validation,
        List<String> blockers,
        List<String> warnings,
        OffsetDateTime generatedAt
) {

    @Builder
    public record ProfilePresetDto(
            UUID id,
            String code,
            String name,
            String subtitle,
            String agentClass,
            String domainCode,
            String description,
            String icon,
            String color,
            String metricProfile,
            List<String> recommendedMetricCodes,
            List<String> requiredMetricCodes,
            List<String> scenarioPackageCodes,
            Map<String, Object> defaultPolicySettings,
            int sortOrder
    ) {
    }

    @Builder
    public record ProfileDraftDto(
            UUID modelId,
            UUID modelVersionId,
            UUID projectId,
            String name,
            String description,
            String status,
            String version,
            String presetCode,
            String agentClass,
            String domainCode,
            String applicabilityScope,
            String responseLanguage,
            String formula,
            BigDecimal verdictPassThreshold,
            BigDecimal verdictWarnThreshold,
            BigDecimal verdictFailThreshold,
            BigDecimal verdictTargetThreshold,
            BigDecimal verdictExcellentThreshold,
            Map<String, Object> scoringSettings,
            ProfilePolicySettingsDto policySettings,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record ProfilePolicySettingsDto(
            String tracingMode,
            String evidencePolicy,
            String costMode,
            BigDecimal maxCostPerRunUsd,
            String approvalLogic,
            String hardGateAction,
            List<String> exclusions,
            Map<String, Object> additionalSettings
    ) {
    }

    @Builder
    public record MetricEditorRowDto(
            UUID ruleId,
            UUID metricId,
            UUID groupId,
            String metricCode,
            String metricName,
            String metricDescription,
            String metricUnit,
            String metricDirection,
            String groupCode,
            String groupName,
            String sourceType,
            BigDecimal weightPercent,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            String aggregation,
            List<String> scenarioTypes,
            String impactMode,
            BigDecimal impactWeightFactor,
            boolean normalizationEnabled,
            String normalizationOverride,
            boolean hardGate,
            String gateMode,
            String hardGateAction,
            String severity,
            boolean included,
            boolean required,
            String requiredReason,
            int sortOrder
    ) {
    }

    @Builder
    public record GroupEditorRowDto(
            UUID ruleId,
            UUID groupId,
            String groupCode,
            String groupName,
            String groupDescription,
            String groupColor,
            String groupIcon,
            BigDecimal weightPercent,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            String aggregation,
            List<String> scenarioTypes,
            String impactMode,
            BigDecimal impactWeightFactor,
            boolean normalizationEnabled,
            String normalizationOverride,
            boolean hardGate,
            String gateMode,
            String hardGateAction,
            String severity,
            boolean included,
            int sortOrder
    ) {
    }

    @Builder
    public record ScenarioPackageDto(
            UUID id,
            String code,
            String name,
            String domainCode,
            String description,
            String icon,
            String color,
            int scenarioCount,
            boolean active,
            boolean selected,
            boolean required,
            int sortOrder
    ) {
    }

    @Builder
    public record ConfigurationSummaryDto(
            int metricCount,
            int includedMetricCount,
            int requiredMetricCount,
            int hardGateCount,
            int scenarioPackageCount,
            int scenarioSetCount,
            int scenarioCount,
            BigDecimal totalMetricWeight,
            BigDecimal totalGroupWeight,
            String weightsStatus,
            String thresholdsStatus,
            String approvalLogic,
            String tracingMode,
            String costMode
    ) {
    }

    @Builder
    public record ExpectedVerdictDto(
            BigDecimal score,
            String label,
            int sampleSize,
            List<VerdictDistributionDto> distribution,
            List<String> warnings
    ) {
    }

    @Builder
    public record VerdictDistributionDto(
            String verdict,
            long count,
            BigDecimal percent
    ) {
    }
}
