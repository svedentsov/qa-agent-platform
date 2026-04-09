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
 * Связь между задачами.
 */
@Table("issue_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IssueLink {

    @Id
    private UUID id;

    @Column("source_issue_id")
    private UUID sourceIssueId;

    @Column("target_issue_id")
    private UUID targetIssueId;

    @Column("link_type")
    private IssueLinkType linkType;

    @Column("created_by")
    private UUID createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    /**
     * Типы связей между задачами.
     */
    public enum IssueLinkType {
        /**
         * Родительская задача (эпик).
         */
        PARENT,

        /**
         * Дочерняя задача (подзадача).
         */
        CHILD,

        /**
         * Блокирует другую задачу.
         */
        BLOCKS,

        /**
         * Заблокировано другой задачей.
         */
        BLOCKED_BY,

        /**
         * Связанная задача.
         */
        RELATED,

        /**
         * Дубликат другой задачи.
         */
        DUPLICATE,

        /**
         * Вытекает из другой задачи.
         */
        CAUSES,

        /**
         * Вызвано другой задачей.
         */
        CAUSED_BY
    }
}
