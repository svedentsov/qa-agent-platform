package com.svedentsov.qa.orchestration.runtime.postrun;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Fenced ownership proof for one durable post-run execution generation. */
record PostRunReviewClaim(
        UUID reviewId,
        long generation,
        UUID claimToken,
        String workerId,
        Instant leaseExpiresAt,
        int attemptCount
) {
    public PostRunReviewClaim {
        Objects.requireNonNull(reviewId, "reviewId");
        Objects.requireNonNull(claimToken, "claimToken");
        Objects.requireNonNull(workerId, "workerId");
        Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
        if (generation < 0 || attemptCount < 1) {
            throw new IllegalArgumentException("generation and attemptCount must be valid");
        }
    }
}
