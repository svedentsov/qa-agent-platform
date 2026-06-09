package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionCategoryQualityDto(
        String categoryKey,
        String categoryName,
        Long fragmentCount,
        Double coverage,
        Double averageConfidence,
        Double averageTestability,
        Double averageRisk,
        Integer weakConfidenceCount,
        Integer missingRequiredFieldCount,
        List<String> issues,
        List<String> recommendations
) {
}
