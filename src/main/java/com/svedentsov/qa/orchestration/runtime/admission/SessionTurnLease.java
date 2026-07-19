package com.svedentsov.qa.orchestration.runtime.admission;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SessionTurnLease(
        UUID sessionId,
        RuntimeWorkClass workClass,
        RuntimeLeaseFence fence,
        RuntimeLeaseStatus status,
        Instant claimedAt,
        Instant heartbeatAt,
        Instant expiresAt,
        Instant cancelRequestedAt
) {
    public SessionTurnLease {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        workClass = Objects.requireNonNull(workClass, "workClass");
        if (workClass != RuntimeWorkClass.INTERACTIVE) {
            throw new IllegalArgumentException("ordinary session lease is interactive-only");
        }
        fence = Objects.requireNonNull(fence, "fence");
        status = Objects.requireNonNull(status, "status");
        claimedAt = Objects.requireNonNull(claimedAt, "claimedAt");
        heartbeatAt = Objects.requireNonNull(heartbeatAt, "heartbeatAt");
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(heartbeatAt)) {
            throw new IllegalArgumentException("expiresAt must be after heartbeatAt");
        }
    }

    public UUID workId() {
        return fence.workId();
    }
}
