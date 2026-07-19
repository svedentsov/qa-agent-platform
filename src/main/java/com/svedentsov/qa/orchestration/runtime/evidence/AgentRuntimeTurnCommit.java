package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;

import java.util.UUID;

public record AgentRuntimeTurnCommit(
        UUID branchId,
        UUID turnId,
        UUID assistantMessageId,
        TurnOutcome outcome,
        String evidenceManifestHash
) {
}
