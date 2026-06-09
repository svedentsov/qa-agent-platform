package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.UUID;

public record SuggestKnowledgeDecompositionCategoryRequest(
        UUID categoryId,
        UUID spaceId,
        String seedText,
        String goal
) {
}
