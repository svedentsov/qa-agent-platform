package com.svedentsov.qa.orchestration.runtime.admission;

import java.time.Instant;
import java.util.Objects;

/** Capacity admission handle intentionally omits tenant/principal bucket keys. */
record CapacityPermit(
        RuntimeWorkClass workClass,
        RuntimeLeaseFence fence,
        RuntimeLeaseStatus status,
        Instant claimedAt,
        Instant heartbeatAt,
        Instant expiresAt,
        Instant cancelRequestedAt
) {
    public CapacityPermit {
        workClass = Objects.requireNonNull(workClass, "workClass");
        fence = Objects.requireNonNull(fence, "fence");
        status = Objects.requireNonNull(status, "status");
        claimedAt = Objects.requireNonNull(claimedAt, "claimedAt");
        heartbeatAt = Objects.requireNonNull(heartbeatAt, "heartbeatAt");
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(heartbeatAt)) {
            throw new IllegalArgumentException("expiresAt must be after heartbeatAt");
        }
    }
}
