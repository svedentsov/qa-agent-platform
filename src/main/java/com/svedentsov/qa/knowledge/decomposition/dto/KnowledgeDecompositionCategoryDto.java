package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionCategory;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionCategoryDto(
        UUID id,
        String key,
        String name,
        String description,
        String formationRules,
        Map<String, Object> outputTemplate,
        Map<String, Object> validationRules,
        Map<String, Object> matchingHints,
        Object examples,
        String defaultFragmentType,
        String defaultRequirementType,
        String defaultPriority,
        Boolean enabled,
        Integer sortOrder,
        String scopeType,
        UUID spaceId,
        UUID projectId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static KnowledgeDecompositionCategoryDto from(
            KnowledgeDecompositionCategory category,
            Map<String, Object> outputTemplate,
            Map<String, Object> validationRules,
            Map<String, Object> matchingHints,
            Object examples) {

        return new KnowledgeDecompositionCategoryDto(
                category.getId(),
                category.getKey(),
                category.getName(),
                category.getDescription(),
                category.getFormationRules(),
                outputTemplate == null ? Map.of() : outputTemplate,
                validationRules == null ? Map.of() : validationRules,
                matchingHints == null ? Map.of() : matchingHints,
                examples == null ? java.util.List.of() : examples,
                category.getDefaultFragmentType(),
                category.getDefaultRequirementType(),
                category.getDefaultPriority(),
                category.getEnabled(),
                category.getSortOrder(),
                category.getScopeType(),
                category.getSpaceId(),
                category.getProjectId(),
                category.getCreatedAt(),
                category.getUpdatedAt()
        );
    }
}
