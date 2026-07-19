package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Objects;
import java.util.UUID;

public record AgentRuntimeRecoverySnapshot(
    AgentRuntimeNativeRunRecord run,
    AgentRuntimeState state,
    int agentCallCount,
    AgentRuntimeDecision pendingDecision,
    UUID pendingToolCallId,
    String pendingIdempotencyKey,
    AgentRuntimeActionSafety pendingActionSafety
) {
    public AgentRuntimeRecoverySnapshot {
        run = Objects.requireNonNull(run, "run");
        state = Objects.requireNonNull(state, "state");
        if (agentCallCount < 0 || agentCallCount > state.iteration()) {
            throw new IllegalArgumentException("agentCallCount is outside reconstructed iteration budget");
        }
        if ((pendingDecision == null) != (pendingIdempotencyKey == null)
            || (pendingDecision == null) != (pendingToolCallId == null)) {
            throw new IllegalArgumentException("pending decision, tool call and idempotency key must be present together");
        }
        if (pendingDecision == null && pendingActionSafety != null) {
            throw new IllegalArgumentException("pending action safety requires a pending decision");
        }
    }

    public boolean hasPendingDecision() {
        return pendingDecision != null;
    }
}
