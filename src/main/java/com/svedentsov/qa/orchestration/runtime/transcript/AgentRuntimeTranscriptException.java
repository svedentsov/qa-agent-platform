package com.svedentsov.qa.orchestration.runtime.transcript;

import java.util.Objects;

public final class AgentRuntimeTranscriptException extends RuntimeException {
    private final AgentRuntimeTranscriptFailureCode code;

    public AgentRuntimeTranscriptException(AgentRuntimeTranscriptFailureCode code, String message) {
        this(code, message, null);
    }

    public AgentRuntimeTranscriptException(
        AgentRuntimeTranscriptFailureCode code,
        String message,
        Throwable cause
    ) {
        super(message == null || message.isBlank() ? "Native transcript failed safely." : message.trim(), cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    public AgentRuntimeTranscriptFailureCode code() {
        return code;
    }

    public boolean retryable() {
        return code.retryable();
    }
}
