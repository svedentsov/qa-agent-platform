package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import java.util.Objects;

public final class CanaryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final CanaryFailureCode code;

    public CanaryException(CanaryFailureCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code");
    }

    public CanaryException(CanaryFailureCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    public CanaryFailureCode code() {
        return code;
    }
}
