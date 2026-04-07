package com.svedentsov.rag.prompt.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO ответа с информацией о категории промптов.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptCategoryResponse(
        UUID id,
        String userId,
        String name,
        String description,
        String code,
        String icon,
        String color,
        Integer sortOrder,
        Boolean isSystem,
        Long promptCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}