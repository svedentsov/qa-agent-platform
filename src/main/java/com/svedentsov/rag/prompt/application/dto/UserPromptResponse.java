package com.svedentsov.rag.prompt.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.rag.prompt.domain.model.PromptVariable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTO ответа с информацией о пользовательском промпте.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserPromptResponse(
        UUID id,
        String userId,
        String name,
        String description,
        UUID categoryId,
        String categoryName,
        String categoryIcon,
        String categoryColor,
        String content,
        List<PromptVariable> variables,
        Long usageCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}