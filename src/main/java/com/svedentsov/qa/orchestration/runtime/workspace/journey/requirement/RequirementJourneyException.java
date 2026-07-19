package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import java.util.Objects;

public final class RequirementJourneyException extends RuntimeException {

    private final RequirementJourneyFailureCode code;

    public RequirementJourneyException(RequirementJourneyFailureCode code, String message) {
        this(code, message, null);
    }

    public RequirementJourneyException(
            RequirementJourneyFailureCode code,
            String message,
            Throwable cause
    ) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    public RequirementJourneyFailureCode code() {
        return code;
    }
}
