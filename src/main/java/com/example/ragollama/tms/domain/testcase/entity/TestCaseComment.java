package com.example.ragollama.tms.domain.testcase.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Комментарий к тест-кейсу.
 */
@Table("test_case_comments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseComment {

    @Id
    private UUID id;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("parent_comment_id")
    private UUID parentCommentId;

    @Column("content")
    private String content;

    @Builder.Default
    @Column("content_type")
    private ContentType contentType = ContentType.TEXT;

    @Builder.Default
    @Column("comment_type")
    private CommentType commentType = CommentType.COMMENT;

    @Column("mentions")
    private String[] mentions;

    @Builder.Default
    @Column("is_resolved")
    private Boolean isResolved = false;

    @Column("resolved_by")
    private String resolvedBy;

    @Column("resolved_at")
    private OffsetDateTime resolvedAt;

    @Column("reactions")
    private Json reactions;

    @Column("attachments")
    private Json attachments;

    @Column("created_by")
    private String createdBy;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_by")
    private String updatedBy;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    @Builder.Default
    @Column("is_edited")
    private Boolean isEdited = false;

    @Builder.Default
    @Column("is_deleted")
    private Boolean isDeleted = false;

    @Column("deleted_by")
    private String deletedBy;

    @Column("deleted_at")
    private OffsetDateTime deletedAt;

    /**
     * Тип содержимого комментария.
     */
    public enum ContentType {
        TEXT, MARKDOWN, HTML
    }

    /**
     * Тип комментария.
     */
    public enum CommentType {
        COMMENT, QUESTION, ANSWER, FEEDBACK, DEFECT_REPORT
    }
}