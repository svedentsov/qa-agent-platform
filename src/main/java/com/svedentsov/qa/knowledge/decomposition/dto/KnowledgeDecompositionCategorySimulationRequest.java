package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionCategorySimulationRequest(
        String text,
        UUID spaceId,
        UUID projectId,
        Map<String, Object> payload
) {
}
