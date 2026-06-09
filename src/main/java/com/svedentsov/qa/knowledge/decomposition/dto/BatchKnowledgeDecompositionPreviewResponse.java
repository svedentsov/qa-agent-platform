package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.UUID;

public record BatchKnowledgeDecompositionPreviewResponse(
        Integer requestedCount,
        Integer completedCount,
        Integer failedCount,
        List<BatchPreviewItem> items
) {
    public record BatchPreviewItem(
            UUID pageId,
            UUID runId,
            String status,
            String qualityStatus,
            Double qualityScore,
            Integer fragmentCount,
            String errorMessage
    ) {
    }
}
