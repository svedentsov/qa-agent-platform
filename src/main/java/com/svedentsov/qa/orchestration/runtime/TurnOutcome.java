package com.svedentsov.qa.orchestration.runtime;

import java.util.Locale;

/**
 * Canonical user-turn outcome. It is independent from transport completion and
 * from the presence of user-facing text.
 */
public enum TurnOutcome {
    SUCCEEDED(true, true),
    FAILED(false, true),
    SKIPPED(false, true),
    BLOCKED(false, true),
    PARTIAL(false, true),
    TIMED_OUT(false, true),
    CANCELLED(false, true),
    PENDING_APPROVAL(false, false),
    CONTROLLED_STOP(false, true),
    PROVIDER_ERROR(false, true),
    BUDGET_EXHAUSTED(false, true);

    private final boolean successful;
    private final boolean terminal;

    TurnOutcome(boolean successful, boolean terminal) {
        this.successful = successful;
        this.terminal = terminal;
    }

    public boolean successful() {
        return successful;
    }

    public boolean terminal() {
        return terminal;
    }

    public static TurnOutcome combine(TurnOutcome current, TurnOutcome observed) {
        TurnOutcome left = current == null ? PARTIAL : current;
        TurnOutcome right = observed == null ? PARTIAL : observed;
        return precedence(right) > precedence(left) ? right : left;
    }

    private static int precedence(TurnOutcome outcome) {
        return switch (outcome) {
            case SUCCEEDED -> 0;
            case PENDING_APPROVAL -> 1;
            case SKIPPED -> 2;
            case CONTROLLED_STOP -> 3;
            case PARTIAL -> 4;
            case BLOCKED -> 5;
            case BUDGET_EXHAUSTED -> 6;
            case CANCELLED -> 7;
            case TIMED_OUT -> 8;
            case PROVIDER_ERROR -> 9;
            case FAILED -> 10;
        };
    }

    public static TurnOutcome fromRuntimeStatus(AgentRuntimeStatus status) {
        if (status == null) {
            return PARTIAL;
        }
        return switch (status) {
            case COMPLETED -> SUCCEEDED;
            case PENDING_APPROVAL -> PENDING_APPROVAL;
            case CONTROLLED_STOP -> CONTROLLED_STOP;
            case PROVIDER_ERROR -> PROVIDER_ERROR;
            case BUDGET_EXHAUSTED -> BUDGET_EXHAUSTED;
            case TIMEOUT -> TIMED_OUT;
            case CANCELLED -> CANCELLED;
            case INCOMPLETE -> PARTIAL;
            case FAILED -> FAILED;
        };
    }

    /** Maps persisted legacy values without ever defaulting an unknown value to success. */
    public static TurnOutcome fromLegacy(String value) {
        if (value == null || value.isBlank()) {
            return PARTIAL;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "COMPLETED", "SUCCESS", "SUCCEEDED" -> SUCCEEDED;
            case "PENDING_APPROVAL", "AWAITING_APPROVAL" -> PENDING_APPROVAL;
            case "CONTROLLED_STOP", "STOPPED" -> CONTROLLED_STOP;
            case "PROVIDER_ERROR" -> PROVIDER_ERROR;
            case "BUDGET_EXHAUSTED" -> BUDGET_EXHAUSTED;
            case "TIMEOUT", "TIMED_OUT" -> TIMED_OUT;
            case "CANCELLED", "CANCELED" -> CANCELLED;
            case "SKIPPED" -> SKIPPED;
            case "BLOCKED", "DENIED_BY_MODE", "BLOCKED_BY_SAFETY" -> BLOCKED;
            case "PARTIAL", "INCOMPLETE" -> PARTIAL;
            case "FAILED", "FAILURE", "ERROR" -> FAILED;
            default -> PARTIAL;
        };
    }
}
