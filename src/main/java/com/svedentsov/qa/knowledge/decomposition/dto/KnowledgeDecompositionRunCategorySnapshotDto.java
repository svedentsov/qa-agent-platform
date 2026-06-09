package com.svedentsov.qa.knowledge.decomposition.dto;

public record KnowledgeDecompositionRunCategorySnapshotDto(
        String key,
        String name,
        String defaultFragmentType,
        String specVersion,
        String specHash
) {
}
