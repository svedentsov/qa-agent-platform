package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactSkillDto(
        UUID id,
        String key,
        String name,
        String description,
        String skillType,
        Map<String, Object> inputContract,
        Map<String, Object> outputContract,
        String status,
        String scopeType,
        UUID spaceId,
        UUID projectId,
        ArtifactSkillVersionDto latestVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
