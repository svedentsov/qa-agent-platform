package com.svedentsov.qa.knowledge.analysis.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MergeKnowledgeAnalysisFragmentsRequest(
        List<UUID> fragmentIds,
        String title,
        String content,
        UUID categoryId,
        String categoryKey,
        Map<String, Object> artifactPayload,
        String reviewStatus,
        String reviewComment
) {
}
