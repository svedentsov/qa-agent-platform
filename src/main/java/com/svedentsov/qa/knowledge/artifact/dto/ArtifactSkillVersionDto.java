package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ArtifactSkillVersionDto(
        UUID id,
        UUID skillId,
        String version,
        String instruction,
        Object examples,
        Object tests,
        String changelog,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
