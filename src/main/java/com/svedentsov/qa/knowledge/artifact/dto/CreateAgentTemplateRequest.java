package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;
import java.util.UUID;
import java.util.List;

public record CreateAgentTemplateRequest(
        String key,
        String name,
        String description,
        String artifactType,
        UUID artifactContractId,
        Map<String, Object> inputPolicy,
        Map<String, Object> reviewPolicy,
        Map<String, Object> publishPolicy,
        List<String> skillKeys,
        List<String> validatorKeys,
        Boolean enabled,
        String scopeType,
        UUID spaceId,
        UUID projectId
) {
}
