package com.svedentsov.qa.issues.application.mapper;

import com.svedentsov.qa.issues.api.dto.IssueCommentDto;
import com.svedentsov.qa.issues.domain.entity.IssueComment;
import org.springframework.stereotype.Component;

/**
 * Маппер для комментариев задач.
 */
@Component
public class IssueCommentMapper {

    public IssueCommentDto toCommentDto(IssueComment comment) {
        return new IssueCommentDto(
                comment.getId(),
                comment.getIssueId(),
                comment.getContent(),
                comment.getAuthorId() != null ? comment.getAuthorId().toString() : null,  // Convert UUID to String
                comment.getCreatedAt(),
                null,  // updatedBy doesn't exist in entity
                null   // updatedAt doesn't exist in entity
        );
    }
}
