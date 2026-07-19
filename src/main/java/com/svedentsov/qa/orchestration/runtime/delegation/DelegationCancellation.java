package com.svedentsov.qa.orchestration.runtime.delegation;

import java.time.Instant;
import java.util.Objects;

record DelegationCancellation(
        Instant requestedAt,
        String requestedBy,
        String reason
) {
    public DelegationCancellation {
        requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
        requestedBy = DelegationValidation.text(requestedBy, "requestedBy", 160);
        reason = DelegationValidation.text(reason, "reason", 1000);
    }
}
