package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactReviewDto(
        UUID id,
        UUID artifactId,
        UUID runId,
        String reviewStatus,
        String reviewer,
        String comment,
        Map<String, Object> metadata,
        OffsetDateTime createdAt
) {
}
