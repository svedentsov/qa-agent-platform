package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * The sole turn-to-task terminal status mapper for orchestration streams.
 */
@Component
@RequiredArgsConstructor
public class TurnTerminalStateCoordinator {

    private final TaskLifecycleService taskService;

    public Mono<Void> terminalize(UUID taskId, TurnOutcome outcome, Throwable failure) {
        TurnOutcome effective = outcome == null ? TurnOutcome.PARTIAL : outcome;
        Mono<Void> transition = switch (effective) {
            case SUCCEEDED -> taskService.completeTask(taskId);
            case PENDING_APPROVAL -> taskService.markTaskPendingApproval(taskId);
            case CONTROLLED_STOP -> taskService.markTaskControlledStop(taskId);
            case TIMED_OUT -> taskService.markTaskTimedOut(taskId);
            case CANCELLED -> taskService.acknowledgeCancellation(taskId);
            case FAILED, SKIPPED, BLOCKED, PARTIAL, PROVIDER_ERROR, BUDGET_EXHAUSTED ->
                taskService.failTaskAfterTerminalResponse(taskId, failure(effective, failure));
        };
        // Reactive repositories never return null. This guard keeps isolated/mock
        // adapters fail-safe while preserving errors from a real publisher.
        return transition == null ? Mono.empty() : transition;
    }

    private Throwable failure(TurnOutcome outcome, Throwable failure) {
        if (failure != null) {
            return failure;
        }
        return new TurnOutcomeException(outcome);
    }

    public static final class TurnOutcomeException extends RuntimeException {
        private final TurnOutcome outcome;

        TurnOutcomeException(TurnOutcome outcome) {
            super("Turn finished with outcome " + outcome.name());
            this.outcome = outcome;
        }

        public TurnOutcome outcome() {
            return outcome;
        }
    }
}
