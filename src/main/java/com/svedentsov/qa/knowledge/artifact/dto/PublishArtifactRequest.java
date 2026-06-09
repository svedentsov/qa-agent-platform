package com.svedentsov.qa.knowledge.artifact.dto;

import java.util.Map;
import java.util.UUID;

public record PublishArtifactRequest(
        UUID targetKnowledgePageId,
        String title,
        Boolean approveIfNeeded,
        Map<String, Object> metadata
) {
}
