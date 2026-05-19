package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderPreviewResponse(
        String agentName,
        String agentLevel,
        String modelName,
        UUID datasetId,
        String datasetName,
        int datasetSampleCount,
        String knowledgeSourceName,
        String checkType,
        String checkTypeLabel,
        String qualityThresholdLabel,
        String expectedJsonSchemaName,
        String baselineLabel,
        int effectiveParallelism,
        String artifactRetentionPolicy,
        List<String> warnings
) {
}
