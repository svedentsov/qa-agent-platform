package com.svedentsov.qa.knowledge.dto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import io.r2dbc.postgresql.codec.Json;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgePageDto(
        UUID id,
        String title,
        String content,
        String status,
        String errorMessage,
        Integer version,
        Long editRevision,
        UUID previousVersionId,
        UUID spaceId,
        String changeDescription,
        UUID sourceFileId,
        Map<String, Object> artifactPayload,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        boolean editable,
        boolean shareManageable
) {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    public static KnowledgePageDto from(KnowledgePage page, ObjectMapper objectMapper) {
        return from(page, objectMapper, true, false);
    }

    public static KnowledgePageDto from(
            KnowledgePage page,
            ObjectMapper objectMapper,
            boolean editable,
            boolean shareManageable
    ) {
        return new KnowledgePageDto(
                page.getId(),
                page.getTitle(),
                page.getContent(),
                page.getStatus(),
                page.getErrorMessage(),
                page.getVersion(),
                page.getEditRevision(),
                page.getPreviousVersionId(),
                page.getSpaceId(),
                page.getChangeDescription(),
                page.getSourceFileId(),
                artifactPayload(page.getArtifactPayloadJson(), objectMapper),
                page.getCreatedAt(),
                page.getUpdatedAt(),
                editable,
                shareManageable
        );
    }

    private static Map<String, Object> artifactPayload(Json json, ObjectMapper objectMapper) {
        if (json == null) {
            return Map.of();
        }

        String raw = json.asString();
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }

        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (Exception ignored) {
            return Map.of("_raw", raw);
        }
    }
}
