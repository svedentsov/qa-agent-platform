package com.svedentsov.qa.prompt.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.prompt.domain.model.PromptVariable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserPromptResponse(
        UUID id,
        String userId,
        String name,
        String description,
        UUID categoryId,
        String categoryName,
        String content,
        List<PromptVariable> variables,
        Long usageCount,
        Boolean isSystemTemplate,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
