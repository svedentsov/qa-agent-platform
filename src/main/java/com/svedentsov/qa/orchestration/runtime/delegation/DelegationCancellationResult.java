package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.UUID;

public record DelegationCancellationResult(
        UUID handleId,
        DelegationCancellationOutcome outcome
) {
    public DelegationCancellationResult {
        handleId = Objects.requireNonNull(handleId, "handleId");
        outcome = Objects.requireNonNull(outcome, "outcome");
    }

    public boolean requested() {
        return outcome == DelegationCancellationOutcome.REQUESTED;
    }
}
