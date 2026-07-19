package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactVerificationPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactContent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Runtime artifact-store adapter for the neutral improvement boundary. */
@Component
public class AgentRuntimeImprovementArtifactAdapter implements ImprovementArtifactVerificationPort {

    private final AgentRuntimeArtifactStore artifactStore;

    public AgentRuntimeImprovementArtifactAdapter(AgentRuntimeArtifactStore artifactStore) {
        this.artifactStore = artifactStore;
    }

    @Override
    public ImprovementArtifactEvidence verify(String artifactId, ImprovementScope scope) {
        ImprovementScope effective = scope == null ? new ImprovementScope(null, null, null, null) : scope;
        AgentRuntimeArtifactContent resolved = artifactStore.resolve(
                artifactId,
                effective.tenantId(),
                effective.projectId(),
                effective.sessionId()
        );
        AgentRuntimeArtifact artifact = resolved.artifact();
        boolean exactScope = artifact != null
                && same(artifactId, artifact.artifactId())
                && coordinateMatches(artifact.metadata(), "tenantId", effective.tenantId())
                && coordinateMatches(artifact.metadata(), "projectId", effective.projectId())
                && coordinateMatches(artifact.metadata(), "workspaceId", effective.workspaceId())
                && coordinateMatches(artifact.metadata(), "sessionId", effective.sessionId());
        String verificationStatus = resolved.status() == AgentRuntimeArtifactResolutionStatus.RESOLVED && exactScope
                ? AgentRuntimeArtifactResolutionStatus.RESOLVED.name()
                : resolved.status() == AgentRuntimeArtifactResolutionStatus.RESOLVED
                ? "SCOPE_IDENTITY_MISMATCH"
                : resolved.status().name();
        return new ImprovementArtifactEvidence(
                artifactId,
                artifact == null ? "" : artifact.kind(),
                artifact == null ? "" : artifact.contentHash(),
                artifact == null ? "" : artifact.schemaVersion(),
                verificationStatus,
                artifact == null ? null : artifact.createdAt(),
                artifact == null ? null : artifact.expiresAt(),
                artifact == null ? Map.of() : artifact.metadata()
        );
    }

    private boolean coordinateMatches(Map<String, Object> metadata, String key, String expected) {
        Object stored = metadata == null ? null : metadata.get(key);
        String storedText = stored == null ? "" : String.valueOf(stored).trim();
        String expectedText = expected == null ? "" : expected.trim();
        return storedText.equals(expectedText);
    }

    private boolean same(String expected, String actual) {
        return expected != null && expected.equals(actual);
    }
}
