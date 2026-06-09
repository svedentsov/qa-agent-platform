package com.svedentsov.qa.knowledge.decomposition.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

public record CreateKnowledgeDecompositionProfileRequest(
        @NotBlank String name,
        String description,
        String domain,
        Map<String, Object> config,
        Boolean publish
) {
}
