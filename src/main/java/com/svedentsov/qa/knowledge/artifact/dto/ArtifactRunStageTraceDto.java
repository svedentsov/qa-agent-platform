package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.Map;

public record ArtifactRunStageTraceDto(
        String stage,
        String status,
        String message,
        OffsetDateTime createdAt,
        Long durationFromPreviousMs,
        Long durationToNextMs,
        Map<String, Object> payload
) {
}
