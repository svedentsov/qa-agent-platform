package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.UUID;

public record KnowledgeDecompositionCategoryVersionHistoryDto(
        UUID categoryId,
        String categoryKey,
        String currentSpecHash,
        List<KnowledgeDecompositionCategoryVersionDto> versions
) {
}
