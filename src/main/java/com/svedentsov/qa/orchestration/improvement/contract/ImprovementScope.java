package com.svedentsov.qa.orchestration.improvement.contract;

/** Neutral scope carried by improvement evidence and candidate boundaries. */
public record ImprovementScope(
        String tenantId,
        String projectId,
        String workspaceId,
        String sessionId
) {
    public ImprovementScope {
        tenantId = normalized(tenantId);
        projectId = normalized(projectId);
        workspaceId = normalized(workspaceId);
        sessionId = normalized(sessionId);
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
