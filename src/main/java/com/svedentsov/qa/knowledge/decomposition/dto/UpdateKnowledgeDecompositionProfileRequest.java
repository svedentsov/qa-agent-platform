package com.svedentsov.qa.knowledge.decomposition.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateKnowledgeDecompositionProfileRequest(
        @NotBlank String name,
        String description,
        String domain,
        String status
) {
}
