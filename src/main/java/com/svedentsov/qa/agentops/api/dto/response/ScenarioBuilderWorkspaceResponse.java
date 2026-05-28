package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderWorkspaceResponse(
        List<AgentOptionDto> agents,
        List<OptionDto> agentLevels,
        List<ModelOptionDto> models,
        List<PromptVersionOptionDto> promptVersions,
        List<BaselineOptionDto> baselineOptions,
        List<DatasetOptionDto> datasets,
        List<KnowledgeSourceOptionDto> knowledgeSources,
        List<OptionDto> checkTypes,
        QualityThresholdDefaultsDto qualityThresholdDefaults,
        List<CriterionTemplateDto> criterionTemplates,
        List<ScenarioBuilderPipelineStepResponse> defaultPipelineSteps,
        ScenarioBuilderRuntimeContractResponse runtimeContract,
        LimitsDto limits
) {

    @Builder
    public record OptionDto(
            String value,
            String label,
            String description
    ) {
    }

    @Builder
    public record AgentOptionDto(
            String id,
            String name,
            String description,
            String level,
            String category,
            List<String> tags
    ) {
    }

    @Builder
    public record ModelOptionDto(
            String id,
            String name,
            String provider,
            boolean available,
            BigDecimal inputUsdPerMillionTokens,
            BigDecimal outputUsdPerMillionTokens
    ) {
    }

    @Builder
    public record PromptVersionOptionDto(
            String id,
            String label,
            boolean active,
            String status
    ) {
    }

    @Builder
    public record BaselineOptionDto(
            UUID id,
            UUID runId,
            String label,
            BigDecimal score,
            String verdict,
            String agentName,
            String modelVersionId,
            UUID projectId,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record DatasetOptionDto(
            UUID id,
            String packageCode,
            String name,
            String description,
            int sampleCount
    ) {
    }

    @Builder
    public record KnowledgeSourceOptionDto(
            UUID id,
            String name,
            String status,
            String description
    ) {
    }

    @Builder
    public record QualityThresholdDefaultsDto(
            BigDecimal functional,
            BigDecimal regression,
            BigDecimal security,
            BigDecimal performance,
            BigDecimal rag,
            BigDecimal contract
    ) {
    }

    @Builder
    public record CriterionTemplateDto(
            String checkType,
            String code,
            String name,
            String description,
            String metricCode,
            BigDecimal weight,
            BigDecimal threshold,
            boolean required,
            String statusRule
    ) {
    }

    @Builder
    public record LimitsDto(
            int maxNameLength,
            int maxGoalLength,
            int maxSuccessCriteriaLength,
            int maxExamples,
            int maxParallelism
    ) {
    }
}
