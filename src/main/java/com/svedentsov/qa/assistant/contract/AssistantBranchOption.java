package com.svedentsov.qa.assistant.contract;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Neutral presentation contract for a user-selectable durable conversation branch. */
public record AssistantBranchOption(
        UUID branchId,
        UUID parentBranchId,
        UUID forkPointTurnId,
        boolean forkPointInclusive,
        boolean active,
        UUID assistantMessageId,
        OffsetDateTime createdAt
) {
    public AssistantBranchOption {
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
