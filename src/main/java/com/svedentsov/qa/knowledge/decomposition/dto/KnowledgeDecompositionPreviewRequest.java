package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionPreviewRequest(
        UUID spaceId,
        Map<String, Object> overrideConfig,
        Boolean generateDrafts,
        UUID profileId,
        UUID profileVersionId
) {
    public KnowledgeDecompositionPreviewRequest(
            UUID spaceId,
            Map<String, Object> overrideConfig,
            Boolean generateDrafts) {
        this(spaceId, overrideConfig, generateDrafts, null, null);
    }

    public boolean shouldGenerateDrafts() {
        return Boolean.TRUE.equals(generateDrafts);
    }
}
