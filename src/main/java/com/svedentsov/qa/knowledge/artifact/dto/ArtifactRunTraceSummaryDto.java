package com.svedentsov.qa.knowledge.artifact.dto;

public record ArtifactRunTraceSummaryDto(
        String responseFormat,
        int contractFieldCount,
        int skillCount,
        int skillOutputContractCount,
        int validatorCount,
        int blockingValidatorCount,
        int eventCount,
        String lastStage,
        String goldenVerdict,
        Double goldenScore,
        Long totalDurationMs
) {
}
