package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.List;

public record ArtifactRunInspectorDto(
        ArtifactRunDto run,
        ArtifactDto artifact,
        List<ArtifactValidationResultDto> validationResults,
        List<ArtifactCitationDto> citations,
        List<ArtifactRunEventDto> events,
        ArtifactRunTraceSummaryDto traceSummary,
        List<ArtifactRunStageTraceDto> stageTimeline
) {
}
