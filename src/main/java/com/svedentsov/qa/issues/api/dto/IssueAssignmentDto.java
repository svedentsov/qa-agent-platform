package com.svedentsov.qa.issues.api.dto;

import com.svedentsov.qa.issues.domain.entity.IssueAssignment;
import com.svedentsov.qa.issues.domain.model.AssigneeType;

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
