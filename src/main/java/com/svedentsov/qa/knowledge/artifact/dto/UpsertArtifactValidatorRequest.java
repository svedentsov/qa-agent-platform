package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;
import java.util.UUID;

public record UpsertArtifactValidatorRequest(
        String key,
        String name,
        String description,
        String validatorType,
        String severity,
        Boolean blocking,
        Map<String, Object> ruleConfig,
        Map<String, Object> inputContract,
        String status,
        String scopeType,
        UUID spaceId,
        UUID projectId
) {
}
