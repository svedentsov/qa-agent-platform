package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseComment;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * Маппер для конвертации TestCaseComment в DTO.
 */
@Slf4j
public class TestCaseCommentMapper {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static TestCaseCommentDto toDto(TestCaseComment entity) {
        if (entity == null) {
            return null;
        }

        return TestCaseCommentDto.builder()
                .id(entity.getId())
                .testCaseId(entity.getTestCaseId())
                .parentCommentId(entity.getParentCommentId())
                .content(entity.getContent())
                .contentType(mapContentType(entity.getContentType()))
                .commentType(mapCommentType(entity.getCommentType()))
                .mentions(entity.getMentions())
                .isResolved(entity.getIsResolved())
                .resolvedBy(entity.getResolvedBy())
                .resolvedAt(entity.getResolvedAt())
                .reactions(parseReactions(entity.getReactions()))
                .attachments(parseAttachments(entity.getAttachments()))
                .createdBy(entity.getCreatedBy())
                .createdAt(entity.getCreatedAt())
                .updatedBy(entity.getUpdatedBy())
                .updatedAt(entity.getUpdatedAt())
                .isEdited(entity.getIsEdited())
                .isDeleted(entity.getIsDeleted())
                .deletedBy(entity.getDeletedBy())
                .deletedAt(entity.getDeletedAt())
                .build();
    }

    private static TestCaseCommentDto.ContentType mapContentType(TestCaseComment.ContentType type) {
        if (type == null) {
            return null;
        }
        return TestCaseCommentDto.ContentType.valueOf(type.name());
    }

    private static TestCaseCommentDto.CommentType mapCommentType(TestCaseComment.CommentType type) {
        if (type == null) {
            return null;
        }
        return TestCaseCommentDto.CommentType.valueOf(type.name());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String[]> parseReactions(io.r2dbc.postgresql.codec.Json reactionsJson) {
        if (reactionsJson == null) {
            return null;
        }
        try {
            String json = reactionsJson.asString();
            if (json == null || json.isBlank()) {
                return null;
            }
            return objectMapper.readValue(json, new TypeReference<Map<String, String[]>>() {
            });
        } catch (Exception e) {
            log.error("Error parsing reactions JSON", e);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseAttachments(io.r2dbc.postgresql.codec.Json attachmentsJson) {
        if (attachmentsJson == null) {
            return null;
        }
        try {
            String json = attachmentsJson.asString();
            if (json == null || json.isBlank()) {
                return null;
            }
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            log.error("Error parsing attachments JSON", e);
            return null;
        }
    }
}
