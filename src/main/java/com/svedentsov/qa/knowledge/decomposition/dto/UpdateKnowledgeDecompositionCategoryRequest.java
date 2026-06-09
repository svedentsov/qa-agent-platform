package com.svedentsov.qa.knowledge.decomposition.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;
import java.util.UUID;

public record UpdateKnowledgeDecompositionCategoryRequest(
        @NotBlank String key,
        @NotBlank String name,
        @NotBlank String description,
        String formationRules,
        Map<String, Object> outputTemplate,
        Map<String, Object> validationRules,
        Map<String, Object> matchingHints,
        Object examples,
        @NotBlank String defaultFragmentType,
        String defaultRequirementType,
        String defaultPriority,
        Boolean enabled,
        Integer sortOrder,
        String scopeType,
        UUID spaceId,
        UUID projectId
) {
}
