package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactValidationResultDto(
        UUID id,
        UUID runId,
        UUID artifactId,
        String validatorKey,
        String status,
        String severity,
        Boolean blocking,
        String fieldPath,
        String message,
        String suggestedFix,
        Map<String, Object> evidence,
        Map<String, Object> metadata,
        OffsetDateTime createdAt
) {
}
