package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

/** Returns a SHA-256 fingerprint of the application files loaded by this process. */
@FunctionalInterface
public interface J4DeploymentArtifactFingerprint {

    String fingerprint();
}
