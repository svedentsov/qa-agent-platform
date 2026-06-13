package com.svedentsov.qa.knowledge.artifact.dto;

public record ArtifactValidatorGateProfileDto(
        String validationMode,
        String gateMode,
        Boolean draftQuality,
        Boolean reviewGate,
        Boolean publishGate,
        Boolean publishOnly,
        Boolean blocksPreview,
        Boolean blocksReview,
        Boolean blocksPublish
) {
}
