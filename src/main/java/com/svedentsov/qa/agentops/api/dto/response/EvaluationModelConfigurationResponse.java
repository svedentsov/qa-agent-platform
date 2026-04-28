package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelConfigurationResponse(
        ModelDto model,
        VersionDto version,
        List<EvaluationModelGroupRuleResponse> groupRules,
        List<EvaluationModelRuleResponse> rules,
        WeightTreeDto weightTree,
        FormulaPreviewDto formulaPreview,
        ScoringSettingsDto scoringSettings,
        List<VerdictRangeDto> verdictRanges,
        EvaluationModelValidationResponse validation,
        LatestSimulationDto latestSimulation,
        HistorySummaryDto historySummary
) {

    @Builder
    public record ModelDto(
            UUID id,
            UUID projectId,
            String name,
            String description,
            String status,
            UUID draftVersionId,
            UUID publishedVersionId,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record VersionDto(
            UUID id,
            UUID modelId,
            String version,
            String status,
            String formula,
            BigDecimal verdictPassThreshold,
            BigDecimal verdictWarnThreshold,
            BigDecimal verdictFailThreshold,
            ScoringSettingsDto scoringSettings,
            OffsetDateTime publishedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record WeightTreeDto(
            BigDecimal totalWeightPercent,
            List<WeightGroupDto> groups
    ) {
    }

    @Builder
    public record WeightGroupDto(
            UUID groupId,
            String groupCode,
            String groupName,
            String groupColor,
            String groupIcon,
            BigDecimal weightPercent,
            List<WeightMetricDto> metrics
    ) {
    }

    @Builder
    public record WeightMetricDto(
            UUID metricId,
            String metricCode,
            String metricName,
            BigDecimal weightPercent,
            boolean hardGate,
            boolean included
    ) {
    }

    @Builder
    public record FormulaPreviewDto(
            String expression,
            String description,
            String scoreScale
    ) {
    }

    @Builder
    public record ScoringSettingsDto(
            boolean normalizationEnabled,
            boolean weightingEnabled,
            String missingDataPolicy,
            int roundingScale,
            BigDecimal partialImpactFactor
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
    public record LatestSimulationDto(
            UUID runId,
            BigDecimal totalScorePercent,
            BigDecimal totalScoreRatio,
            String verdict,
            String status,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record HistorySummaryDto(
            List<EvaluationModelHistoryResponse.ModelRunDto> runs,
            List<AgentOpsAuditEventResponse> auditEvents
    ) {
    }
}
