package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.Map;

public record CreateKnowledgeDecompositionProfileVersionRequest(
        Map<String, Object> config,
        Boolean publish
) {
}
