package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;
import java.util.UUID;

/** Secret token plus monotonic generation presented by every lease owner mutation. */
record RuntimeLeaseFence(
        UUID workId,
        String ownerId,
        UUID claimToken,
        long generation
) {
    public RuntimeLeaseFence {
        workId = Objects.requireNonNull(workId, "workId");
        ownerId = requireText(ownerId, "ownerId");
        claimToken = Objects.requireNonNull(claimToken, "claimToken");
        if (generation < 1) {
            throw new IllegalArgumentException("generation must be at least one");
        }
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
