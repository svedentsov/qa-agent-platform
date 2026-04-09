package com.svedentsov.rag.issues.api.dto;

import com.svedentsov.rag.issues.domain.entity.IssueAssignment;
import com.svedentsov.rag.issues.domain.model.AssigneeType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для назначения задачи.
 */
public record IssueAssignmentDto(
        UUID id,
        UUID IssueId,
        UUID assigneeId,
        AssigneeType assigneeType,
        String agentType,
        String assignedBy,
        OffsetDateTime assignedAt,
        IssueAssignment.AssignmentStatus status,
        String result,
        OffsetDateTime completedAt
) {
}
