package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioBuilderDraftRequest(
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
        List<ScenarioCriterionDto> criteria,
        Boolean requireHumanApproval,
        Boolean saveArtifacts,
        Boolean compareWithBaseline,
        UUID baselineId,
        Map<String, Object> testDataConfig,
        Map<String, Object> edgeCasesConfig,
        Map<String, Object> negativeScenariosConfig,
        Map<String, Object> loadRunConfig,
        Map<String, Object> traceCheckConfig,
        Map<String, Object> pipelineConfig,
        String createdBy
) {

    @Builder
    public record ScenarioCriterionDto(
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
}
