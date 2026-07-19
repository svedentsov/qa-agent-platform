package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

public final class ReleaseGateException extends RuntimeException {
    private final ReleaseFailureCode code;

    public ReleaseGateException(ReleaseFailureCode code, String message) {
        super(message);
        this.code = java.util.Objects.requireNonNull(code, "code");
    }

    public ReleaseGateException(ReleaseFailureCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = java.util.Objects.requireNonNull(code, "code");
    }

    public ReleaseFailureCode code() {
        return code;
    }
}
