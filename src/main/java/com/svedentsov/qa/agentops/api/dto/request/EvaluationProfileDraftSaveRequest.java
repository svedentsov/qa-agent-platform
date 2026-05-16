package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvaluationProfileDraftSaveRequest(
        UUID projectId,
        String name,
        String description,
        String presetCode,
        String agentClass,
        String domainCode,
        String applicabilityScope,
        String responseLanguage,
        List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> metricRules,
        List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules,
        List<UUID> scenarioPackageIds,
        ProfilePolicySettingsRequest policySettings,
        VersionParametersRequest versionParameters,
        String updatedBy
) {

    @Builder
    public record ProfilePolicySettingsRequest(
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
    public record VersionParametersRequest(
            String formula,
            BigDecimal verdictPassThreshold,
            BigDecimal verdictWarnThreshold,
            BigDecimal verdictFailThreshold,
            BigDecimal verdictTargetThreshold,
            BigDecimal verdictExcellentThreshold,
            Map<String, Object> normalizationConfig
    ) {
    }
}
