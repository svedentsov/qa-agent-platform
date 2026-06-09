package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ArtifactCitationDto(
        UUID id,
        UUID artifactId,
        String artifactFieldPath,
        String sourceType,
        UUID sourcePageId,
        UUID sourceFileId,
        UUID analysisFragmentId,
        String sourceFragmentKey,
        String sourcePath,
        String sourceSnippet,
        Double confidence,
        OffsetDateTime createdAt
) {
}
