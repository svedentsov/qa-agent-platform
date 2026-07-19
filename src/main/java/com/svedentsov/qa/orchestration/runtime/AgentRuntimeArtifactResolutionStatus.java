package com.svedentsov.qa.orchestration.runtime;

public enum AgentRuntimeArtifactResolutionStatus {
    RESOLVED,
    NOT_FOUND,
    UNRESOLVABLE_LEGACY_REFERENCE,
    CHECKSUM_MISMATCH,
    EXPIRED,
    ACCESS_DENIED
}
