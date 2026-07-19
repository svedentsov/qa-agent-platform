package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TurnTerminalStateCoordinatorTest {

    @ParameterizedTest
    @EnumSource(TurnOutcome.class)
    void mapsEveryOutcomeToExactlyItsTerminalTransition(TurnOutcome outcome) {
        TaskLifecycleService tasks = mock(TaskLifecycleService.class);
        UUID taskId = UUID.randomUUID();
        RuntimeException supplied = new RuntimeException("internal");
        stub(tasks, taskId, outcome);

        StepVerifier.create(new TurnTerminalStateCoordinator(tasks).terminalize(taskId, outcome, supplied))
                .verifyComplete();

        switch (outcome) {
            case SUCCEEDED -> verify(tasks).completeTask(taskId);
            case PENDING_APPROVAL -> verify(tasks).markTaskPendingApproval(taskId);
            case CONTROLLED_STOP -> verify(tasks).markTaskControlledStop(taskId);
            case TIMED_OUT -> verify(tasks).markTaskTimedOut(taskId);
            case CANCELLED -> verify(tasks).acknowledgeCancellation(taskId);
            default -> verify(tasks).failTaskAfterTerminalResponse(taskId, supplied);
        }
    }

    @Test
    void nullOutcomeAndFailureBecomeTypedPartialFailure() {
        TaskLifecycleService tasks = mock(TaskLifecycleService.class);
        UUID taskId = UUID.randomUUID();
        when(tasks.failTaskAfterTerminalResponse(eq(taskId), any())).thenReturn(Mono.empty());

        StepVerifier.create(new TurnTerminalStateCoordinator(tasks).terminalize(taskId, null, null))
                .verifyComplete();

        ArgumentCaptor<Throwable> failure = ArgumentCaptor.forClass(Throwable.class);
        verify(tasks).failTaskAfterTerminalResponse(eq(taskId), failure.capture());
        assertThat(failure.getValue()).isInstanceOf(TurnTerminalStateCoordinator.TurnOutcomeException.class);
        assertThat(((TurnTerminalStateCoordinator.TurnOutcomeException) failure.getValue()).outcome())
                .isEqualTo(TurnOutcome.PARTIAL);
    }

    @Test
    void nullPublisherFromIsolatedAdapterFailsSafe() {
        TaskLifecycleService tasks = mock(TaskLifecycleService.class);
        StepVerifier.create(new TurnTerminalStateCoordinator(tasks)
                        .terminalize(UUID.randomUUID(), TurnOutcome.SUCCEEDED, null))
                .verifyComplete();
    }

    private void stub(TaskLifecycleService tasks, UUID taskId, TurnOutcome outcome) {
        switch (outcome) {
            case SUCCEEDED -> when(tasks.completeTask(taskId)).thenReturn(Mono.empty());
            case PENDING_APPROVAL -> when(tasks.markTaskPendingApproval(taskId)).thenReturn(Mono.empty());
            case CONTROLLED_STOP -> when(tasks.markTaskControlledStop(taskId)).thenReturn(Mono.empty());
            case TIMED_OUT -> when(tasks.markTaskTimedOut(taskId)).thenReturn(Mono.empty());
            case CANCELLED -> when(tasks.acknowledgeCancellation(taskId)).thenReturn(Mono.empty());
            default -> when(tasks.failTaskAfterTerminalResponse(eq(taskId), any())).thenReturn(Mono.empty());
        }
    }
}
