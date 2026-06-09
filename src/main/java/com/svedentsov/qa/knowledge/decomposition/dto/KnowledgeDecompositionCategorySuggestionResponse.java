package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionCategorySuggestionResponse(
        CreateKnowledgeDecompositionCategoryRequest suggestion,
        List<String> rationale,
        List<String> warnings,
        List<KnowledgeDecompositionCategoryConflictDto> conflicts
) {
}
