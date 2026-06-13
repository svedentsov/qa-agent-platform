package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactGoldenEvaluationDto(
        UUID runId,
        UUID artifactId,
        String datasetId,
        String datasetName,
        String artifactType,
        String verdict,
        Double score,
        Double payloadMatchScore,
        List<String> missingPayloadKeys,
        List<String> changedPayloadKeys,
        Double markdownCoverage,
        List<String> missingMarkdownFragments,
        Double validationCoverage,
        List<String> missingValidationResults,
        List<String> changedValidationResults,
        Boolean runStatusMatched,
        Boolean qualityStatusMatched,
        Boolean qualityScorePassed,
        List<String> recommendations,
        Map<String, Object> summary
) {
}
