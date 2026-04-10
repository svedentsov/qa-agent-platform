package com.svedentsov.qa.issues.application.mapper;

import com.svedentsov.qa.issues.api.dto.IssueAssignmentDto;
import com.svedentsov.qa.issues.domain.entity.IssueAssignment;
import org.springframework.stereotype.Component;

/**
 * Маппер для назначений задач.
 */
@Component
public class IssueAssignmentMapper {

    public IssueAssignmentDto toAssignmentDto(IssueAssignment assignment) {
        return new IssueAssignmentDto(
                assignment.getId(),
                assignment.getIssueId(),
                assignment.getAssigneeId(),
                assignment.getAssigneeType(),
                assignment.getAgentType(),
                assignment.getAssignedBy() != null ? assignment.getAssignedBy().toString() : null,  // Convert UUID to String
                assignment.getAssignedAt(),
                assignment.getStatus(),
                assignment.getResult(),
                assignment.getCompletedAt()
        );
    }
}
