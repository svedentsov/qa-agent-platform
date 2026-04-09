package com.svedentsov.rag.issues.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Комментарий к задаче.
 */
@Table("issue_comments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueComment {

    @Id
    private UUID id;

    @Column("issue_id")
    private UUID issueId;

    @Column("parent_comment_id")
    private UUID parentCommentId;  // Для вложенных комментариев

    @Column("content")
    private String content;

    @Column("author_id")
    private UUID authorId;

    @Column("author_type")
    private String authorType;  // "HUMAN" или "AGENT"

    @Column("agent_type")
    private String agentType;  // Тип агента, если комментарий от агента

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Column("is_internal")
    @Builder.Default
    private Boolean isInternal = false;  // Внутренний комментарий (не виден заказчику)

    @Column("is_from_agent")
    @Builder.Default
    private Boolean isFromAgent = false;  // Комментарий от AI-агента
}
