package com.svedentsov.qa.knowledge.decomposition.dto;

public record KnowledgeDecompositionCategoryConflictDto(
        String categoryKey,
        String categoryName,
        String conflictType,
        String field,
        String value,
        String message
) {
}
