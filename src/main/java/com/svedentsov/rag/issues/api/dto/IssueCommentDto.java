package com.svedentsov.rag.issues.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для комментария к задаче.
 */
public record IssueCommentDto(
        UUID id,
        UUID IssueId,
        String content,
        String createdBy,
        OffsetDateTime createdAt,
        String updatedBy,
        OffsetDateTime updatedAt
) {
}
