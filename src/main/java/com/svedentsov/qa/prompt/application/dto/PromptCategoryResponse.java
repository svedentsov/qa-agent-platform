package com.svedentsov.qa.prompt.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptCategoryResponse(
        UUID id,
        String userId,
        String name,
        String description,
        String code,
        Integer sortOrder,
        Boolean isSystem,
        Long promptCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
