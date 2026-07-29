package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The single framework-free definition of legal batch-run lifecycle transitions.
 */
public final class PushEvaluationStateMachine {

    public enum Event {
        EXPLICIT_START,
        STAGE_SUCCEEDED,
        TERMINAL_FAILURE,
        CANCEL_REQUESTED
    }

    private static final Map<RunStatus, Set<RunStatus>> ALLOWED = allowedTransitions();

    public RunStatus next(RunStatus current, Event event) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(event, "event");
        RunStatus target = switch (event) {
            case EXPLICIT_START -> current == RunStatus.UPLOADED
                    ? RunStatus.VALIDATING
                    : illegal(current, event);
            case STAGE_SUCCEEDED -> switch (current) {
                case VALIDATING -> RunStatus.EVALUATING;
                case EVALUATING -> RunStatus.AGGREGATING;
                case AGGREGATING -> RunStatus.COMPLETED;
                default -> illegal(current, event);
            };
            case TERMINAL_FAILURE -> working(current)
                    ? RunStatus.FAILED
                    : illegal(current, event);
            case CANCEL_REQUESTED -> cancellable(current)
                    ? RunStatus.CANCELLED
                    : illegal(current, event);
        };
        requireTransition(current, target);
        return target;
    }

    public void requireTransition(RunStatus current, RunStatus target) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(target, "target");
        if (!ALLOWED.getOrDefault(current, Set.of()).contains(target)) {
            throw new IllegalStateException(
                    "Illegal Push Quality state transition: " + current + " -> " + target
            );
        }
    }

    public boolean working(RunStatus status) {
        return status == RunStatus.VALIDATING
                || status == RunStatus.EVALUATING
                || status == RunStatus.AGGREGATING;
    }

    public boolean terminal(RunStatus status) {
        return status == RunStatus.COMPLETED
                || status == RunStatus.FAILED
                || status == RunStatus.CANCELLED;
    }

    private boolean cancellable(RunStatus status) {
        return status == RunStatus.UPLOADED || working(status);
    }

    private static RunStatus illegal(RunStatus current, Event event) {
        throw new IllegalStateException(
                "Illegal Push Quality event " + event + " in state " + current
        );
    }

    private static Map<RunStatus, Set<RunStatus>> allowedTransitions() {
        Map<RunStatus, Set<RunStatus>> transitions = new EnumMap<>(RunStatus.class);
        transitions.put(RunStatus.UPLOADED, Set.of(
                RunStatus.VALIDATING,
                RunStatus.CANCELLED
        ));
        transitions.put(RunStatus.VALIDATING, Set.of(
                RunStatus.EVALUATING,
                RunStatus.FAILED,
                RunStatus.CANCELLED
        ));
        transitions.put(RunStatus.EVALUATING, Set.of(
                RunStatus.AGGREGATING,
                RunStatus.FAILED,
                RunStatus.CANCELLED
        ));
        transitions.put(RunStatus.AGGREGATING, Set.of(
                RunStatus.COMPLETED,
                RunStatus.FAILED,
                RunStatus.CANCELLED
        ));
        transitions.put(RunStatus.COMPLETED, Set.of());
        transitions.put(RunStatus.FAILED, Set.of());
        transitions.put(RunStatus.CANCELLED, Set.of());
        return Map.copyOf(transitions);
    }
}
