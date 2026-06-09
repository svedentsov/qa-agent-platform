package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionPerformanceGuardrailsDto(
        Integer sourceCharacters,
        Integer actualFragments,
        Integer maxRecommendedFragments,
        Integer recommendedMaxSectionChars,
        Boolean largeDocument,
        Boolean exceedsFragmentLimit,
        Boolean resumeRecommended,
        List<String> warnings
) {
}
