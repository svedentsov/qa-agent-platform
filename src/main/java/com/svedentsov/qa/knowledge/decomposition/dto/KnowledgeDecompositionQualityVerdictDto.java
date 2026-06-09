package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionQualityVerdictDto(
        String readinessStatus,
        String message,
        Boolean readyForDraftGeneration,
        Boolean readyForPersist,
        List<String> recommendedActions
) {
}
