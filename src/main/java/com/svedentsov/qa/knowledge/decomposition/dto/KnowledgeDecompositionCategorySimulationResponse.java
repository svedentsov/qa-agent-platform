package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;

public record KnowledgeDecompositionCategorySimulationResponse(
        String categoryKey,
        String categoryName,
        Double score,
        String reason,
        List<String> matchedKeywords,
        List<String> matchedPatterns,
        Map<String, Object> extractedPayload,
        List<String> requiredFields,
        List<String> missingRequiredFields,
        List<String> warnings,
        List<KnowledgeDecompositionCategoryConflictDto> conflicts
) {
}
