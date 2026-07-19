package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Set;

/**
 * Restart policy for a decision that was durably pending when the process stopped.
 */
public enum AgentRuntimeActionSafety {
    PURE_READ(true),
    IDEMPOTENT_READ(true),
    IDEMPOTENT_WRITE(false),
    SIDE_EFFECT(false),
    TERMINAL(false),
    PLANNER_REPAIR(false);

    private static final Set<String> PURE_READ_TYPES = Set.of(
        "CAPABILITY_SEARCH", "CAPABILITY_DESCRIBE", "SESSION_SEARCH", "SKILL_VIEW",
        "SOURCE_LIST", "SOURCE_RESOLVE", "SOURCE_READ", "SOURCE_SEARCH"
    );
    private static final Set<String> IDEMPOTENT_READ_TYPES = Set.of("CALL_RAG");

    private final boolean automaticallyResumable;

    AgentRuntimeActionSafety(boolean automaticallyResumable) {
        this.automaticallyResumable = automaticallyResumable;
    }

    public boolean automaticallyResumable() {
        return automaticallyResumable;
    }

    public static AgentRuntimeActionSafety classify(AgentRuntimeDecision decision) {
        if (decision == null || decision.type() == null) {
            return SIDE_EFFECT;
        }
        String type = decision.type().name().toUpperCase(Locale.ROOT);
        if (PURE_READ_TYPES.contains(type)) {
            return PURE_READ;
        }
        if (IDEMPOTENT_READ_TYPES.contains(type)) {
            return IDEMPOTENT_READ;
        }
        if ("FINAL_ANSWER".equals(type) || "CONTROLLED_STOP".equals(type)) {
            return TERMINAL;
        }
        return SIDE_EFFECT;
    }
}
