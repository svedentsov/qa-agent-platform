package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;

public record ArtifactBatchStageTimingDto(
        String stage,
        String label,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        Long durationSeconds,
        Boolean running
) {
}
