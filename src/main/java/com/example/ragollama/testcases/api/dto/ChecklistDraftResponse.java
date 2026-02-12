package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.ChecklistDraft;

import java.time.Instant;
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
        Instant reviewedAt,
        String reviewComments,
        Instant createdAt,
        Instant updatedAt
) {
}