package com.svedentsov.qa.orchestration.runtime;

public final class AgentRuntimeArtifactPersistenceException extends RuntimeException {
    public static final String CODE = "ARTIFACT_PERSISTENCE_FAILED";

    public AgentRuntimeArtifactPersistenceException(String message, Throwable cause) {
        super(CODE + ": " + message, cause);
    }

    public AgentRuntimeArtifactPersistenceException(String message) {
        this(message, null);
    }
}
