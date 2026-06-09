package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionCategoryMetadataDto(
        List<String> fragmentTypes,
        List<String> requirementTypes,
        List<String> priorities,
        List<String> scopeTypes
) {
}
