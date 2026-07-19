package com.svedentsov.qa.orchestration.conversation.projection;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

record ConversationProjectionInboxClaim(
        UUID eventId,
        String consumerName,
        UUID claimToken,
        Instant claimedAt,
        Instant leaseExpiresAt,
        int attemptCount
) {
    public ConversationProjectionInboxClaim {
        Objects.requireNonNull(eventId, "eventId");
        consumerName = Objects.requireNonNull(consumerName, "consumerName").trim();
        Objects.requireNonNull(claimToken, "claimToken");
        Objects.requireNonNull(claimedAt, "claimedAt");
        Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
        if (consumerName.isEmpty() || !leaseExpiresAt.isAfter(claimedAt) || attemptCount < 1) {
            throw new IllegalArgumentException("Invalid projection inbox claim");
        }
    }
}
