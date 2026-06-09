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
        UUID previousVersionId,
        UUID spaceId,
        String changeDescription,
        UUID sourceFileId,
        UUID sourcePageId,
        UUID decompositionCategoryId,
        String sourceFragmentId,
        String decompositionCategoryKey,
        String sourceFragmentType,
        String sourcePath,
        Integer sourceOrder,
        String sourceContentHash,
        UUID decompositionRunId,
        Boolean testModelSource,
        String requirementType,
        String requirementPriority,
        Double classificationConfidence,
        String classificationReason,
        Map<String, Object> artifactPayload,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    public static KnowledgePageDto from(KnowledgePage page, ObjectMapper objectMapper) {
        return new KnowledgePageDto(
                page.getId(),
                page.getTitle(),
                page.getContent(),
                page.getStatus(),
                page.getErrorMessage(),
                page.getVersion(),
                page.getPreviousVersionId(),
                page.getSpaceId(),
                page.getChangeDescription(),
                page.getSourceFileId(),
                page.getSourcePageId(),
                page.getDecompositionCategoryId(),
                page.getSourceFragmentId(),
                page.getDecompositionCategoryKey(),
                page.getSourceFragmentType(),
                page.getSourcePath(),
                page.getSourceOrder(),
                page.getSourceContentHash(),
                page.getDecompositionRunId(),
                page.getTestModelSource(),
                page.getRequirementType(),
                page.getRequirementPriority(),
                page.getClassificationConfidence(),
                page.getClassificationReason(),
                artifactPayload(page.getArtifactPayloadJson(), objectMapper),
                page.getCreatedAt(),
                page.getUpdatedAt()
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
