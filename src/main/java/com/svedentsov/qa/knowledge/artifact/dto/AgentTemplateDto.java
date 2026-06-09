package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AgentTemplateDto(
        UUID id,
        String key,
        String name,
        String description,
        String artifactType,
        Map<String, Object> inputPolicy,
        UUID artifactContractId,
        Map<String, Object> reviewPolicy,
        Map<String, Object> publishPolicy,
        List<String> skillKeys,
        List<String> validatorKeys,
        Boolean enabled,
        String scopeType,
        UUID spaceId,
        UUID projectId,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
