package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_comments")
public class AgentComment {

    @Id
    private UUID id;

    private UUID testCaseId;
    private UUID projectId;

    // Author
    private String authorAgent;
    private String authorType; // AGENT, HUMAN, SYSTEM

    // Content
    private String content;
    private String commentType; // REVIEW, SUGGESTION, QUESTION, ISSUE, RESOLUTION

    // Mentions
    private String[] mentions;

    // Related entities
    private UUID parentCommentId;
    private UUID relatedTestCaseId;
    private UUID relatedDelegationId;

    // Status
    private Boolean isResolved;
    private String resolvedBy;
    private OffsetDateTime resolvedAt;

    // Reactions (JSON)
    private String reactions;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public enum CommentType {
        REVIEW,
        SUGGESTION,
        QUESTION,
        ISSUE,
        RESOLUTION
    }

    public enum AuthorType {
        AGENT,
        HUMAN,
        SYSTEM
    }
}
