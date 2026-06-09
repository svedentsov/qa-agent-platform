package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionGoldenDatasetDto(
        String id,
        String name,
        String description,
        String documentPattern,
        List<String> expectedFragmentTypes,
        List<String> expectedCategoryKeys,
        Double minCoverageScore,
        Double maxDuplicateRate,
        Integer minTraceableFragments
) {
}
