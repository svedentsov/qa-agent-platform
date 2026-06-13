package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;

public record ArtifactGoldenDatasetDto(
        String id,
        String name,
        String artifactType,
        Map<String, Object> sourcePage,
        Map<String, Object> expectedPayload,
        List<String> expectedMarkdownContains,
        List<ArtifactGoldenValidationExpectationDto> expectedValidationResults,
        Map<String, Object> expectedRun
) {
}
