package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactDecompositionBatchDto(
        UUID id,
        UUID sourcePageId,
        String sourcePageTitle,
        String sourceContentHash,
        UUID decompositionRunId,
        String idempotencyKey,
        String status,
        String stage,
        Integer totalRuns,
        Integer queuedRuns,
        Integer runningRuns,
        Integer previewReadyRuns,
        Integer needsReviewRuns,
        Integer failedRuns,
        Integer cancelledRuns,
        Integer completedRuns,
        Integer progressPercent,
        UUID activeRunId,
        String activeTemplateKey,
        String activeTemplateName,
        String activeArtifactType,
        OffsetDateTime lastActivityAt,
        Long elapsedSeconds,
        Boolean stale,
        Long staleSeconds,
        Long staleThresholdSeconds,
        String activityLabel,
        List<ArtifactBatchStageTimingDto> stageTimings,
        List<ArtifactBatchTemplateTimingDto> templateTimings,
        Long averageRunSeconds,
        Long maxRunSeconds,
        List<UUID> runIds,
        List<ArtifactDecompositionBatchRunDto> items,
        List<ArtifactRunDto> runs,
        Map<String, Object> options,
        String requestedBy,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
