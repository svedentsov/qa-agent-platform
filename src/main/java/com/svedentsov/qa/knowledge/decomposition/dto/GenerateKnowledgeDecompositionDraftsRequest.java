package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;
import java.util.UUID;

public record GenerateKnowledgeDecompositionDraftsRequest(
        UUID projectId,
        List<UUID> fragmentIds,
        Integer maxDraftsPerFragment,
        Boolean includePending,
        Boolean includeRejected,
        Boolean createTestCases
) {
    public int safeMaxDraftsPerFragment() {
        if (maxDraftsPerFragment == null) {
            return 3;
        }
        return Math.max(1, Math.min(10, maxDraftsPerFragment));
    }

    public boolean shouldIncludePending() {
        return includePending == null || includePending;
    }

    public boolean shouldIncludeRejected() {
        return Boolean.TRUE.equals(includeRejected);
    }

    public boolean shouldCreateTestCases() {
        return Boolean.TRUE.equals(createTestCases);
    }
}
