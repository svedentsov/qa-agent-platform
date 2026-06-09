package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;

public record KnowledgeDecompositionCategoryValidationResult(
        boolean valid,
        List<String> errors,
        List<String> warnings,
        Map<String, List<String>> fieldErrors,
        List<KnowledgeDecompositionCategoryConflictDto> conflicts
) {
    public KnowledgeDecompositionCategoryValidationResult(
            boolean valid,
            List<String> errors,
            List<String> warnings) {

        this(valid, errors, warnings, Map.of(), List.of());
    }

    public static KnowledgeDecompositionCategoryValidationResult valid(List<String> warnings) {
        return new KnowledgeDecompositionCategoryValidationResult(true, List.of(), warnings == null ? List.of() : warnings);
    }

    public static KnowledgeDecompositionCategoryValidationResult invalid(List<String> errors, List<String> warnings) {
        return new KnowledgeDecompositionCategoryValidationResult(false, errors == null ? List.of() : errors, warnings == null ? List.of() : warnings);
    }
}
