package com.svedentsov.qa.orchestration.runtime;

public record AgentRuntimeArtifactContent(
        AgentRuntimeArtifactResolutionStatus status,
        AgentRuntimeArtifact artifact,
        String content
) {
    public AgentRuntimeArtifactContent {
        status = status == null ? AgentRuntimeArtifactResolutionStatus.NOT_FOUND : status;
        content = content == null ? "" : content;
    }

    public boolean resolved() {
        return status == AgentRuntimeArtifactResolutionStatus.RESOLVED;
    }
}
