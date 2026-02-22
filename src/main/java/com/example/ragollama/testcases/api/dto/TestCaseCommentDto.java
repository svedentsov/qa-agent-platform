package com.example.ragollama.testcases.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для комментария к тест-кейсу (используется в API ответах).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseCommentDto {

    private UUID id;
    private UUID testCaseId;
    private UUID parentCommentId;
    private String content;
    private ContentType contentType;
    private CommentType commentType;
    private String[] mentions;
    private Boolean isResolved;
    private String resolvedBy;
    private OffsetDateTime resolvedAt;
    private Map<String, String[]> reactions;
    private Map<String, Object> attachments;
    private String createdBy;
    private OffsetDateTime createdAt;
    private String updatedBy;
    private OffsetDateTime updatedAt;
    private Boolean isEdited;
    private Boolean isDeleted;
    private String deletedBy;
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
