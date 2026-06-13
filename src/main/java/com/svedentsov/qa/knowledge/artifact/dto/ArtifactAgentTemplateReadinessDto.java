package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;
import java.util.UUID;

public record ArtifactAgentTemplateReadinessDto(
        UUID templateId,
        String templateKey,
        String templateName,
        String artifactType,
        String status,
        int score,
        boolean strictSchemaReady,
        String responseFormat,
        int contractFieldCount,
        int selectedSkillCount,
        int skillsWithOutputContract,
        int selectedValidatorCount,
        int blockingValidatorCount,
        int draftGateCount,
        int reviewGateCount,
        int publishGateCount,
        List<String> issues,
        List<String> warnings
) {
}
