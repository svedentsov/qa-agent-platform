package com.svedentsov.rag.issues.api.dto;

import com.svedentsov.rag.issues.domain.model.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Ответ с данными задачи.
 */
public record IssueResponse(
        UUID id,
        UUID projectId,
        String title,
        String description,
        IssueType type,
        IssuePriority priority,
        IssueSeverity severity,
        IssueStatus status,
        IssueResolution resolution,
        AssigneeType assigneeType,
        UUID assigneeId,
        UUID reporterId,
        OffsetDateTime dueDate,
        Integer estimatedHours,
        Integer actualHours,
        UUID workflowStateId,
        String createdBy,
        OffsetDateTime createdAt,
        String updatedBy,
        OffsetDateTime updatedAt,
        OffsetDateTime resolvedAt
) {
}
