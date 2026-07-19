package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.UUID;

public record DelegationResultCommit(
        DelegationResult result,
        UUID outboxId,
        String eventKey
) {
    public DelegationResultCommit {
        result = Objects.requireNonNull(result, "result");
        if ((outboxId == null) != (eventKey == null)) {
            throw new IllegalArgumentException("outboxId and eventKey must be both present or both absent");
        }
        if (eventKey != null) {
            eventKey = DelegationValidation.text(eventKey, "eventKey", 280);
        }
    }

    public boolean reentryRequired() {
        return outboxId != null;
    }
}
