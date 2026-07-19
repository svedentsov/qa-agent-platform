package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

public final class ExploratoryJourneyException extends RuntimeException {
    private final ExploratoryFailureCode code;

    public ExploratoryJourneyException(ExploratoryFailureCode code, String message) {
        super(message);
        this.code = java.util.Objects.requireNonNull(code, "code");
    }

    public ExploratoryJourneyException(ExploratoryFailureCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = java.util.Objects.requireNonNull(code, "code");
    }

    public ExploratoryFailureCode code() {
        return code;
    }
}
