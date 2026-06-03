package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;

import java.time.OffsetDateTime;
import java.util.UUID;

public record KnowledgeDecompositionRunDto(
        UUID id,
        UUID fileId,
        String sourceType,
        UUID sourceId,
        UUID spaceId,
        String status,
        String requestedBy,
        Integer totalFragments,
        Integer createdCount,
        Integer updatedCount,
        Integer skippedCount,
        Integer errorCount,
        String errorMessage,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static KnowledgeDecompositionRunDto from(KnowledgeDecompositionRun run) {
        return new KnowledgeDecompositionRunDto(
                run.getId(),
                run.getFileId(),
                run.getSourceType(),
                run.getSourceId(),
                run.getSpaceId(),
                run.getStatus(),
                run.getRequestedBy(),
                run.getTotalFragments(),
                run.getCreatedCount(),
                run.getUpdatedCount(),
                run.getSkippedCount(),
                run.getErrorCount(),
                run.getErrorMessage(),
                run.getStartedAt(),
                run.getCompletedAt(),
                run.getCreatedAt(),
                run.getUpdatedAt()
        );
    }
}
