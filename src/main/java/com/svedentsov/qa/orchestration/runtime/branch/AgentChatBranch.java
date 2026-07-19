package com.svedentsov.qa.orchestration.runtime.branch;

import java.util.Objects;
import java.util.UUID;

/** Immutable database projection of a server-owned chat branch. */
record AgentChatBranch(
        UUID branchId,
        UUID sessionId,
        String branchKind,
        UUID parentBranchId,
        UUID forkPointTurnId,
        boolean active,
        long optimisticVersion
) {
    AgentChatBranch {
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(branchKind, "branchKind");
    }
}
