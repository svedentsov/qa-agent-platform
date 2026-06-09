package com.svedentsov.qa.knowledge.analysis.dto;

import java.util.Map;
import java.util.UUID;

public record UpdateKnowledgeAnalysisFragmentReviewRequest(
        String reviewStatus,
        String title,
        String content,
        String sourceSnippet,
        String sourcePath,
        UUID categoryId,
        String categoryKey,
        String fragmentType,
        String priority,
        Map<String, Object> artifactPayload,
        Boolean testModelSource,
        Double confidence,
        Double testabilityScore,
        Double riskScore,
        String reviewComment
) {
}
