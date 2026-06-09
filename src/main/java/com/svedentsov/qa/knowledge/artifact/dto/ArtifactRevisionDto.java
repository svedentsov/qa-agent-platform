package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactRevisionDto(
        UUID id,
        UUID artifactId,
        UUID runId,
        Integer revisionNumber,
        String changeType,
        String title,
        Map<String, Object> payload,
        String renderedMarkdown,
        Map<String, Object> diffSummary,
        String createdBy,
        OffsetDateTime createdAt
) {
}
