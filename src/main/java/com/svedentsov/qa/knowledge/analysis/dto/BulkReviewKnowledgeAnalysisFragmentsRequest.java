package com.svedentsov.qa.knowledge.analysis.dto;

import java.util.List;
import java.util.UUID;

public record BulkReviewKnowledgeAnalysisFragmentsRequest(
        List<UUID> fragmentIds,
        String reviewStatus,
        String reviewComment,
        UUID categoryId,
        String categoryKey,
        String fragmentType,
        String priority,
        Boolean testModelSource
) {
}
