package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Immutable position of one fresh or recovered runtime turn. */
record AgentRuntimeLoopCursor(
        AgentRuntimeState state,
        UUID taskId,
        List<Map<String, Object>> trace,
        int agentCalls,
        AgentRuntimeLoopProgress progress
) {
    AgentRuntimeLoopCursor {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(trace, "trace");
        if (agentCalls < 0) {
            throw new IllegalArgumentException("agentCalls must be non-negative");
        }
        Objects.requireNonNull(progress, "progress").record(state);
    }

    AgentRuntimeLoopCursor(
            AgentRuntimeState state,
            UUID taskId,
            List<Map<String, Object>> trace,
            int agentCalls
    ) {
        this(state, taskId, trace, agentCalls, new AgentRuntimeLoopProgress(state));
    }

    AgentRuntimeLoopCursor advance(AgentRuntimeState nextState, int nextAgentCalls) {
        return new AgentRuntimeLoopCursor(nextState, taskId, trace, nextAgentCalls, progress);
    }
}
