package com.svedentsov.qa.orchestration.runtime.state;

/** Immutable pure state snapshot. */
public record RuntimeMachineState(
        RuntimePhase phase,
        int iteration,
        int capabilityCalls,
        int observationCount,
        long transitionSequence,
        RuntimeTerminalOutcome terminalOutcome
) {
    public RuntimeMachineState {
        if (phase == null) throw new IllegalArgumentException("phase is required");
        if (iteration < 0 || capabilityCalls < 0 || observationCount < 0 || transitionSequence < 0) {
            throw new IllegalArgumentException("runtime counters must be non-negative");
        }
        if (phase.terminal() != (terminalOutcome != null)) {
            throw new IllegalArgumentException("terminal phase and outcome must agree");
        }
        if (terminalOutcome != null && terminalOutcome.phase() != phase) {
            throw new IllegalArgumentException("terminal outcome does not match phase");
        }
    }

    public static RuntimeMachineState initial() {
        return new RuntimeMachineState(RuntimePhase.CREATED, 0, 0, 0, 0, null);
    }

    public boolean terminal() {
        return phase.terminal();
    }
}
