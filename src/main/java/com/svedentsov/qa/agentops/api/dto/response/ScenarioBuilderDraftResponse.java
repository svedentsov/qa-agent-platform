package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioBuilderDraftResponse(
        UUID draftId,
        UUID projectId,
        String packageCode,
        String name,
        String goal,
        String agentId,
        String agentLevel,
        String promptVersionId,
        String modelId,
        UUID datasetId,
        UUID knowledgeSourceId,
        String checkType,
        BigDecimal qualityThreshold,
        UUID expectedJsonSchemaArtifactId,
        String expectedJsonSchemaName,
        String successCriteria,
        List<ScenarioBuilderCriterionDto> criteria,
        boolean requireHumanApproval,
        boolean saveArtifacts,
        boolean compareWithBaseline,
        UUID baselineId,
        Map<String, Object> testDataConfig,
        Map<String, Object> edgeCasesConfig,
        Map<String, Object> negativeScenariosConfig,
        Map<String, Object> loadRunConfig,
        Map<String, Object> traceCheckConfig,
        Map<String, Object> pipelineConfig,
        String status,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        ValidationDto validation,
        ScenarioBuilderPreviewResponse preview,
        ScenarioBuilderEstimateResponse estimate,
        List<ScenarioBuilderPipelineStepResponse> pipeline
) {

    @Builder
    public record ScenarioBuilderCriterionDto(
            String code,
            String name,
            String description,
            String metricCode,
            BigDecimal weight,
            BigDecimal threshold,
            Boolean required,
            String statusRule
    ) {
    }

    @Builder
    public record ValidationDto(
            boolean valid,
            List<FieldErrorDto> errors,
            List<String> warnings
    ) {
    }

    @Builder
    public record FieldErrorDto(
            String field,
            String message
    ) {
    }
}
