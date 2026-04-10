package com.svedentsov.rag.issues.api.dto;

import com.svedentsov.rag.issues.domain.model.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ответ с данными задачи.
 */
public record IssueResponse(
        UUID id,
        String key,
        UUID projectId,
        String title,
        String summary,
        String description,
        IssueType type,
        IssuePriority priority,
        IssueSeverity severity,
        IssueStatus status,
        IssueResolution resolution,
        AssigneeType assigneeType,
        UUID assigneeId,
        String assigneeName,
        UUID reporterId,
        OffsetDateTime dueDate,
        Integer estimatedHours,
        Integer actualHours,
        UUID workflowStateId,
        String createdBy,
        OffsetDateTime createdAt,
        String updatedBy,
        OffsetDateTime updatedAt,
        OffsetDateTime resolvedAt,
        Integer commentCount,
        List<Map<String, Object>> labels
) {
}
