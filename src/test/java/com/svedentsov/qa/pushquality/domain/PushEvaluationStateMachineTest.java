package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationStateMachine.Event;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationStateMachineTest {

    private final PushEvaluationStateMachine stateMachine = new PushEvaluationStateMachine();

    @Test
    void followsTheOnlySuccessfulBatchPath() {
        assertThat(stateMachine.next(RunStatus.UPLOADED, Event.EXPLICIT_START))
                .isEqualTo(RunStatus.VALIDATING);
        assertThat(stateMachine.next(RunStatus.VALIDATING, Event.STAGE_SUCCEEDED))
                .isEqualTo(RunStatus.EVALUATING);
        assertThat(stateMachine.next(RunStatus.EVALUATING, Event.STAGE_SUCCEEDED))
                .isEqualTo(RunStatus.AGGREGATING);
        assertThat(stateMachine.next(RunStatus.AGGREGATING, Event.STAGE_SUCCEEDED))
                .isEqualTo(RunStatus.COMPLETED);
    }

    @Test
    void rejectsAutoStartStageSkippingAndTerminalMutation() {
        assertThatThrownBy(() -> stateMachine.next(
                RunStatus.UPLOADED,
                Event.STAGE_SUCCEEDED
        )).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> stateMachine.requireTransition(
                RunStatus.UPLOADED,
                RunStatus.EVALUATING
        )).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> stateMachine.next(
                RunStatus.COMPLETED,
                Event.CANCEL_REQUESTED
        )).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void permitsOnlyWorkingFailureAndCancellableStates() {
        assertThat(stateMachine.next(RunStatus.VALIDATING, Event.TERMINAL_FAILURE))
                .isEqualTo(RunStatus.FAILED);
        assertThat(stateMachine.next(RunStatus.EVALUATING, Event.CANCEL_REQUESTED))
                .isEqualTo(RunStatus.CANCELLED);
        assertThat(stateMachine.next(RunStatus.UPLOADED, Event.CANCEL_REQUESTED))
                .isEqualTo(RunStatus.CANCELLED);
    }
}
