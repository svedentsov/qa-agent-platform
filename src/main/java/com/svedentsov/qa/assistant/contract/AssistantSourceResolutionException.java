package com.svedentsov.qa.assistant.contract;

import java.util.Objects;
import java.util.UUID;

/** Standalone failure used by tests and non-runtime implementations of the source boundary. */
public final class AssistantSourceResolutionException extends RuntimeException {
    private final AssistantSourceFailureCode code;
    private final UUID sourceId;

    public AssistantSourceResolutionException(
            AssistantSourceFailureCode code,
            UUID sourceId,
            Throwable cause
    ) {
        super(Objects.requireNonNull(code, "code").publicMessage(), cause);
        this.code = code;
        this.sourceId = sourceId;
    }

    public AssistantSourceFailureCode code() {
        return code;
    }

    public UUID sourceId() {
        return sourceId;
    }

    public boolean retryable() {
        return code.retryable();
    }
}
