package com.svedentsov.qa.orchestration.runtime.state;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuntimeStateMachineTest {

    @Test
    void canonicalExecutionIsImmutableCountedAndReplayable() {
        List<RuntimeTransition> transitions = List.of(
                new RuntimeTransition.StartPlanning(),
                new RuntimeTransition.BeginExecution(),
                new RuntimeTransition.RecordObservation(true),
                new RuntimeTransition.BeginExecution(),
                new RuntimeTransition.RecordObservation(false),
                new RuntimeTransition.Finish(RuntimeTerminalOutcome.SUCCEEDED)
        );

        RuntimeMachineState state = RuntimeStateMachine.replay(transitions);

        assertThat(state.phase()).isEqualTo(RuntimePhase.COMPLETED);
        assertThat(state.iteration()).isEqualTo(2);
        assertThat(state.capabilityCalls()).isEqualTo(1);
        assertThat(state.observationCount()).isEqualTo(2);
        assertThat(state.transitionSequence()).isEqualTo(transitions.size());
        assertThat(state.terminalOutcome()).isEqualTo(RuntimeTerminalOutcome.SUCCEEDED);
    }

    @Test
    void approvalPauseIsNonTerminalAndResumePreservesCounters() {
        RuntimeMachineState state = RuntimeStateMachine.replay(List.of(
                new RuntimeTransition.StartPlanning(), new RuntimeTransition.BeginExecution(),
                new RuntimeTransition.AwaitApproval()
        ));
        assertThat(state.phase()).isEqualTo(RuntimePhase.AWAITING_APPROVAL);
        assertThat(state.terminal()).isFalse();

        RuntimeMachineState resumed = RuntimeStateMachine.apply(state, new RuntimeTransition.ResumeApproval());
        assertThat(resumed.phase()).isEqualTo(RuntimePhase.EXECUTING);
        assertThat(resumed.iteration()).isZero();
    }

    @Test
    void everyTerminalOutcomeIsTerminalExactlyOnce() {
        for (RuntimeTerminalOutcome outcome : RuntimeTerminalOutcome.values()) {
            RuntimeMachineState planning = RuntimeStateMachine.apply(
                    RuntimeMachineState.initial(), new RuntimeTransition.StartPlanning());
            RuntimeMachineState terminal = RuntimeStateMachine.apply(planning, new RuntimeTransition.Finish(outcome));
            assertThat(terminal.terminal()).as(outcome.name()).isTrue();
            assertThat(terminal.phase()).isEqualTo(outcome.phase());
            assertThatThrownBy(() -> RuntimeStateMachine.apply(
                    terminal, new RuntimeTransition.Finish(outcome)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("terminal runtime state");
        }
    }

    @Test
    void invalidTransitionsAndStateShapesFailClosed() {
        assertThatThrownBy(() -> RuntimeStateMachine.apply(
                RuntimeMachineState.initial(), new RuntimeTransition.BeginExecution()))
                .isInstanceOf(IllegalStateException.class);
        RuntimeMachineState planning = RuntimeStateMachine.apply(
                RuntimeMachineState.initial(), new RuntimeTransition.StartPlanning());
        assertThatThrownBy(() -> RuntimeStateMachine.apply(planning, new RuntimeTransition.ResumeApproval()))
                .isInstanceOf(IllegalStateException.class);
        RuntimeMachineState executing = RuntimeStateMachine.apply(planning, new RuntimeTransition.BeginExecution());
        assertThatThrownBy(() -> RuntimeStateMachine.apply(
                executing, new RuntimeTransition.Finish(RuntimeTerminalOutcome.SUCCEEDED)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.COMPLETED, 0, 0, 0, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.CREATED, -1, 0, 0, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeTransition.Finish(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RuntimeStateMachine.apply(null, new RuntimeTransition.StartPlanning()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RuntimeStateMachine.apply(RuntimeMachineState.initial(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorRejectsEveryCounterAndTerminalMismatchIndependently() {
        assertThatThrownBy(() -> new RuntimeMachineState(null, 0, 0, 0, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.CREATED, -1, 0, 0, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.CREATED, 0, -1, 0, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.CREATED, 0, 0, -1, 0, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(RuntimePhase.CREATED, 0, 0, 0, -1, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(
                RuntimePhase.CREATED, 0, 0, 0, 0, RuntimeTerminalOutcome.SUCCEEDED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeMachineState(
                RuntimePhase.COMPLETED, 0, 0, 0, 0, RuntimeTerminalOutcome.FAILED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void replayTreatsNullAsEmptyAndRestrictedSuccessOutcomesRequirePlanning() {
        assertThat(RuntimeStateMachine.replay(null)).isEqualTo(RuntimeMachineState.initial());

        RuntimeMachineState planning = RuntimeStateMachine.apply(
                RuntimeMachineState.initial(), new RuntimeTransition.StartPlanning());
        RuntimeMachineState executing = RuntimeStateMachine.apply(
                planning, new RuntimeTransition.BeginExecution());
        assertThatThrownBy(() -> RuntimeStateMachine.apply(
                executing, new RuntimeTransition.Finish(RuntimeTerminalOutcome.SUCCEEDED)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> RuntimeStateMachine.apply(
                executing, new RuntimeTransition.Finish(RuntimeTerminalOutcome.CONTROLLED_STOP)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> RuntimeStateMachine.apply(
                executing, new RuntimeTransition.Finish(RuntimeTerminalOutcome.BUDGET_EXHAUSTED)))
                .isInstanceOf(IllegalStateException.class);

        RuntimeMachineState failed = RuntimeStateMachine.apply(
                executing, new RuntimeTransition.Finish(RuntimeTerminalOutcome.FAILED));
        assertThat(failed.terminalOutcome()).isEqualTo(RuntimeTerminalOutcome.FAILED);
    }

    @Test
    void seededPropertyCorpusNeverTransitionsAfterTerminalOrLosesReplayParity() {
        Random random = new Random(201L);
        for (int scenario = 0; scenario < 2_000; scenario++) {
            List<RuntimeTransition> transitions = new ArrayList<>();
            transitions.add(new RuntimeTransition.StartPlanning());
            int iterations = random.nextInt(12);
            for (int iteration = 0; iteration < iterations; iteration++) {
                transitions.add(new RuntimeTransition.BeginExecution());
                if (random.nextInt(4) == 0) {
                    transitions.add(new RuntimeTransition.AwaitApproval());
                    transitions.add(new RuntimeTransition.ResumeApproval());
                }
                transitions.add(new RuntimeTransition.RecordObservation(random.nextBoolean()));
            }
            RuntimeTerminalOutcome outcome = RuntimeTerminalOutcome.values()[
                    random.nextInt(RuntimeTerminalOutcome.values().length)];
            transitions.add(new RuntimeTransition.Finish(outcome));

            RuntimeMachineState first = RuntimeStateMachine.replay(transitions);
            RuntimeMachineState second = RuntimeStateMachine.replay(List.copyOf(transitions));
            assertThat(first).isEqualTo(second);
            assertThat(first.terminal()).isTrue();
            assertThat(first.transitionSequence()).isEqualTo(transitions.size());
        }
    }
}
