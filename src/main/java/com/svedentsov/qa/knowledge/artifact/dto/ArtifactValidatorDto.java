package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record ArtifactValidatorDto(
        UUID id,
        String key,
        String name,
        String description,
        String validatorType,
        String severity,
        Boolean blocking,
        ArtifactValidatorGateProfileDto gateProfile,
        Map<String, Object> ruleConfig,
        Map<String, Object> inputContract,
        String status,
        String scopeType,
        UUID spaceId,
        UUID projectId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
