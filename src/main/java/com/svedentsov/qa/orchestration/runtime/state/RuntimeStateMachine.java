package com.svedentsov.qa.orchestration.runtime.state;

import java.util.List;

/** Pure deterministic reducer: no framework, serialization, persistence, clock or random dependencies. */
public final class RuntimeStateMachine {

    private RuntimeStateMachine() { }

    public static RuntimeMachineState apply(RuntimeMachineState current, RuntimeTransition transition) {
        if (current == null || transition == null) throw new IllegalArgumentException("state and transition are required");
        if (current.terminal()) throw new IllegalStateException("terminal runtime state cannot transition");
        long sequence = current.transitionSequence() + 1;
        return switch (transition) {
            case RuntimeTransition.StartPlanning ignored -> {
                requirePhase(current, RuntimePhase.CREATED);
                yield copy(current, RuntimePhase.PLANNING, current.iteration(), current.capabilityCalls(),
                        current.observationCount(), sequence, null);
            }
            case RuntimeTransition.BeginExecution ignored -> {
                requirePhase(current, RuntimePhase.PLANNING);
                yield copy(current, RuntimePhase.EXECUTING, current.iteration(), current.capabilityCalls(),
                        current.observationCount(), sequence, null);
            }
            case RuntimeTransition.RecordObservation value -> {
                requirePhase(current, RuntimePhase.EXECUTING);
                yield copy(current, RuntimePhase.PLANNING, current.iteration() + 1,
                        current.capabilityCalls() + (value.capabilityCall() ? 1 : 0),
                        current.observationCount() + 1, sequence, null);
            }
            case RuntimeTransition.AwaitApproval ignored -> {
                requirePhase(current, RuntimePhase.EXECUTING);
                yield copy(current, RuntimePhase.AWAITING_APPROVAL, current.iteration(), current.capabilityCalls(),
                        current.observationCount(), sequence, null);
            }
            case RuntimeTransition.ResumeApproval ignored -> {
                requirePhase(current, RuntimePhase.AWAITING_APPROVAL);
                yield copy(current, RuntimePhase.EXECUTING, current.iteration(), current.capabilityCalls(),
                        current.observationCount(), sequence, null);
            }
            case RuntimeTransition.Finish value -> {
                requireTerminalSource(current, value.outcome());
                yield copy(current, value.outcome().phase(), current.iteration(), current.capabilityCalls(),
                        current.observationCount(), sequence, value.outcome());
            }
        };
    }

    public static RuntimeMachineState replay(List<? extends RuntimeTransition> transitions) {
        RuntimeMachineState state = RuntimeMachineState.initial();
        for (RuntimeTransition transition : transitions == null ? List.<RuntimeTransition>of() : transitions) {
            state = apply(state, transition);
        }
        return state;
    }

    private static void requireTerminalSource(RuntimeMachineState state, RuntimeTerminalOutcome outcome) {
        if ((outcome == RuntimeTerminalOutcome.SUCCEEDED
                || outcome == RuntimeTerminalOutcome.CONTROLLED_STOP
                || outcome == RuntimeTerminalOutcome.BUDGET_EXHAUSTED)
                && state.phase() != RuntimePhase.PLANNING) {
            throw new IllegalStateException(outcome + " requires PLANNING phase");
        }
    }

    private static void requirePhase(RuntimeMachineState state, RuntimePhase expected) {
        if (state.phase() != expected) {
            throw new IllegalStateException("expected " + expected + " but was " + state.phase());
        }
    }

    private static RuntimeMachineState copy(RuntimeMachineState ignored, RuntimePhase phase, int iteration,
                                            int calls, int observations, long sequence,
                                            RuntimeTerminalOutcome outcome) {
        return new RuntimeMachineState(phase, iteration, calls, observations, sequence, outcome);
    }
}
