package com.svedentsov.qa.knowledge.decomposition.dto;

public record KnowledgeDecompositionCategoryDiffDto(
        String field,
        Object currentValue,
        Object snapshotValue,
        String changeType
) {
}
