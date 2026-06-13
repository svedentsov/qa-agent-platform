package com.svedentsov.qa.knowledge.artifact.dto;

public record ArtifactGoldenValidationExpectationDto(
        String validatorKey,
        String status,
        String severity,
        Boolean blocking,
        String fieldPath
) {
}
