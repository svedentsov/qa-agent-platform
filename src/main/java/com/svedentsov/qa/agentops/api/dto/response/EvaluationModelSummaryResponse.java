package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record EvaluationModelSummaryResponse(
        UUID id,
        UUID projectId,
        String name,
        String description,
        String status,
        String applicabilityScope,
        String responseLanguage,
        String profileKind,
        String profileCode,
        String domainCode,
        UUID inheritsFromModelId,
        boolean baseProfile,
        boolean starred,
        int overrideCount,
        int conflictCount,
        UUID draftVersionId,
        UUID publishedVersionId,
        String createdBy,
        String lastChangedBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime archivedAt
) {
}
