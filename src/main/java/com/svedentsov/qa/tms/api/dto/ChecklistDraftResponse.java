package com.svedentsov.qa.tms.api.dto;

import com.svedentsov.qa.tms.domain.testcase.entity.ChecklistDraft;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ChecklistDraftResponse(
        UUID id,
        UUID sourceId,
        UUID projectId,
        ChecklistDraft.DraftStatus status,
        List<DraftItemDto> draftItems,
        String generatedByAgent,
        boolean humanReviewed,
        String reviewedBy,
        OffsetDateTime reviewedAt,
        String reviewComments,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<UUID> testCaseIds
) {
}
