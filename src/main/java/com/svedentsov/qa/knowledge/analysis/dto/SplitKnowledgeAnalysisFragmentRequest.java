package com.svedentsov.qa.knowledge.analysis.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SplitKnowledgeAnalysisFragmentRequest(
        List<SplitPart> parts,
        String reviewStatus,
        String reviewComment
) {
    public record SplitPart(
            String title,
            String content,
            String sourceSnippet,
            String sourcePath,
            UUID categoryId,
            String categoryKey,
            String fragmentType,
            String priority,
            Map<String, Object> artifactPayload
    ) {
    }
}
