package com.svedentsov.qa.knowledge.artifact.dto;

public record ArtifactAgentReadinessSummaryDto(
        int totalTemplates,
        int readyTemplates,
        int warningTemplates,
        int blockedTemplates,
        int missingContractSchemas,
        int missingSkillOutputContracts,
        int missingBlockingValidators,
        int missingDraftGates,
        int missingReviewGates,
        int missingPublishGates,
        int strictSchemaTemplates
) {
}
