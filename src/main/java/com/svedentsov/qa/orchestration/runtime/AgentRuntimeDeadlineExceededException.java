package com.svedentsov.qa.orchestration.runtime;

import java.time.Instant;
import java.util.Objects;

/**
 * Typed, secret-free signal that the absolute deadline of one runtime turn was exhausted.
 */
public final class AgentRuntimeDeadlineExceededException extends RuntimeException {

    private final Instant deadline;
    private final String stage;

    public AgentRuntimeDeadlineExceededException(Instant deadline, String stage) {
        super("Agent runtime deadline exceeded during " + normalizeStage(stage) + ".");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.stage = normalizeStage(stage);
    }

    public Instant deadline() {
        return deadline;
    }

    public String stage() {
        return stage;
    }

    private static String normalizeStage(String value) {
        if (value == null || value.isBlank()) {
            return "runtime";
        }
        String normalized = value.trim().replaceAll("[^A-Za-z0-9._-]", "-");
        return normalized.isBlank() ? "runtime" : normalized;
    }
}
