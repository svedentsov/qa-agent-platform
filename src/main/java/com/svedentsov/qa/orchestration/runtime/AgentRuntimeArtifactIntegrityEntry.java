package com.svedentsov.qa.orchestration.runtime;

/**
 * Fail-closed inventory result for one durable artifact envelope.
 */
public record AgentRuntimeArtifactIntegrityEntry(
        String artifactId,
        AgentRuntimeArtifactResolutionStatus status,
        boolean excludedFromEvidence,
        String reasonCode,
        String remediation,
        String snapshotHash
) {
}
