package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.UUID;

public record ReorderKnowledgeDecompositionCategoriesRequest(
        List<UUID> categoryIds
) {
}
