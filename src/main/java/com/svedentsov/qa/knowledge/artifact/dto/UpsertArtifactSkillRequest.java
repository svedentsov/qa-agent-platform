package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record UpsertArtifactSkillRequest(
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
        String version,
        String instruction,
        List<Object> examples,
        List<Object> tests,
        String changelog
) {
}
