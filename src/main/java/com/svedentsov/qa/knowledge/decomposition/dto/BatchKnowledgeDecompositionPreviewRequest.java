package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record BatchKnowledgeDecompositionPreviewRequest(
        List<UUID> pageIds,
        UUID spaceId,
        Map<String, Object> overrideConfig,
        Boolean generateDrafts,
        Integer maxPages,
        UUID profileId,
        UUID profileVersionId
) {
    public int safeMaxPages() {
        if (maxPages == null) {
            return 20;
        }
        return Math.max(1, Math.min(100, maxPages));
    }
}
