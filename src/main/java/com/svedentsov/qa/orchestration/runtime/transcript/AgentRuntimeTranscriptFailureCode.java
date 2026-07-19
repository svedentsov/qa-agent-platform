package com.svedentsov.qa.orchestration.runtime.transcript;

public enum AgentRuntimeTranscriptFailureCode {
    TRANSCRIPT_DISABLED(false),
    REPOSITORY_UNAVAILABLE(true),
    CORRELATION_REQUIRED(false),
    INVALID_TRANSCRIPT(false),
    PAYLOAD_TOO_LARGE(false),
    CHECKPOINT_CONFLICT(true),
    TOOL_PAIR_MISSING(false),
    RECOVERY_ACTION_REQUIRED(false),
    RECOVERY_LEASE_UNAVAILABLE(true),
    TOOLSET_CHANGED(false);

    private final boolean retryable;

    AgentRuntimeTranscriptFailureCode(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
