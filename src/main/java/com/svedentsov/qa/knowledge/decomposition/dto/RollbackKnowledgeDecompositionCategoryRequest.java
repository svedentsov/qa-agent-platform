package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.UUID;

public record RollbackKnowledgeDecompositionCategoryRequest(
        UUID runId,
        String specHash
) {
}
