package com.svedentsov.qa.orchestration.runtime.branch;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** User-selectable durable branch represented by one assistant message on that branch. */
public record AgentChatBranchOption(
        UUID branchId,
        UUID parentBranchId,
        UUID forkPointTurnId,
        boolean forkPointInclusive,
        boolean active,
        UUID assistantMessageId,
        OffsetDateTime createdAt
) {
    public AgentChatBranchOption {
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
