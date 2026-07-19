package com.svedentsov.qa.orchestration.improvement.contract;

/** Resolves and checksum-verifies one artifact inside an exact trusted scope. */
public interface ImprovementArtifactVerificationPort {

    ImprovementArtifactEvidence verify(String artifactId, ImprovementScope scope);
}
