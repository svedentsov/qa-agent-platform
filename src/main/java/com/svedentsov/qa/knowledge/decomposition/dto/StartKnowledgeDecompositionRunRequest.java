package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.Map;
import java.util.UUID;

public record StartKnowledgeDecompositionRunRequest(
        UUID spaceId,
        Boolean previewOnly,
        Boolean generateDrafts,
        String runMode,
        Map<String, Object> overrideConfig,
        UUID profileId,
        UUID profileVersionId
) {
    public StartKnowledgeDecompositionRunRequest(UUID spaceId) {
        this(spaceId, false, false, null, null, null, null);
    }

    public StartKnowledgeDecompositionRunRequest(
            UUID spaceId,
            Boolean previewOnly,
            Boolean generateDrafts,
            String runMode,
            Map<String, Object> overrideConfig) {
        this(spaceId, previewOnly, generateDrafts, runMode, overrideConfig, null, null);
    }

    public boolean isPreviewOnly() {
        return Boolean.TRUE.equals(previewOnly);
    }

    public boolean shouldGenerateDrafts() {
        return Boolean.TRUE.equals(generateDrafts);
    }
}
