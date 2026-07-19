package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Tracks the last committed in-memory state so timeout completion preserves observations. */
final class AgentRuntimeLoopProgress {
    private final AtomicReference<AgentRuntimeState> latest;

    AgentRuntimeLoopProgress(AgentRuntimeState initial) {
        this.latest = new AtomicReference<>(Objects.requireNonNull(initial, "initial"));
    }

    void record(AgentRuntimeState state) {
        latest.set(Objects.requireNonNull(state, "state"));
    }

    AgentRuntimeState latest() {
        return latest.get();
    }
}
