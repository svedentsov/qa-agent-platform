package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker.CircuitKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker.CircuitPermit;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker.PermitOutcome;
import com.svedentsov.qa.pushquality.application.PushSemanticRetryPolicy.RetryDecision;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.BudgetRejection;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.ReservationCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.FailureReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.BudgetType;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.OperationStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/**
 * Persists attempt transitions and couples retry/circuit/metrics decisions.
 */
@Component
public final class PushSemanticStageRuntimeCoordinator {

    private final PushSemanticStageAttemptPort attempts;
    private final SemanticBudgetLedgerPort budgets;
    private final PushSemanticRetryPolicy retryPolicy;
    private final PushSemanticCircuitBreaker circuitBreaker;
    private final PushQualityMetricsPort metrics;

    public PushSemanticStageRuntimeCoordinator(
        PushSemanticStageAttemptPort attempts,
        SemanticBudgetLedgerPort budgets,
        PushSemanticRetryPolicy retryPolicy,
        PushSemanticCircuitBreaker circuitBreaker,
        PushQualityMetricsPort metrics
    ) {
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
        this.retryPolicy = Objects.requireNonNull(
            retryPolicy,
            "retryPolicy"
        );
        this.circuitBreaker = Objects.requireNonNull(
            circuitBreaker,
            "circuitBreaker"
        );
        this.metrics = Objects.requireNonNull(metrics, "metrics");
    }

    public Mono<StartDecision> queueAndStart(
        PushSemanticStageAttempt queued,
        ReservationCommand budgetCommand,
        CircuitKey circuitKey,
        Instant now
    ) {
        Objects.requireNonNull(queued, "queued");
        requireBudgetBinding(queued, budgetCommand);
        Objects.requireNonNull(circuitKey, "circuitKey");
        Objects.requireNonNull(now, "now");
        if (queued.status() != AttemptStatus.QUEUED) {
            return Mono.error(new IllegalArgumentException(
                "semantic runtime requires a queued attempt"
            ));
        }
        return attempts.putQueuedIfAbsent(queued)
            .flatMap(write -> {
                PushSemanticStageAttempt stored = write.attempt();
                if (stored.status() != AttemptStatus.QUEUED) {
                    return Mono.just(StartDecision.replay(stored));
                }
                PushSemanticStageAttempt running =
                    stored.start(now);
                return Mono.defer(() -> budgets.reserve(budgetCommand))
                    // Admission can fail before returning a decision (for
                    // example a DB schema guard). Persist a terminal attempt
                    // before propagating the error to the fail-closed receipt.
                    // No model was invoked: do not invent usage or a permit.
                    .onErrorResume(error -> attempts.markRunning(running)
                        .flatMap(active -> attempts.finish(active.complete(
                            AttemptStatus.FAILED,
                            null,
                            FailureReason.UNKNOWN_RUNTIME_FAILURE,
                            0,
                            0,
                            now
                        )))
                        .then(Mono.error(error)))
                    .flatMap(reservation -> {
                        if (!reservation.accepted()) {
                            FailureReason reason = budgetFailure(
                                reservation.rejection()
                            );
                            recordBudgetRejection(
                                reservation.rejection()
                            );
                            return attempts.markRunning(running)
                                .flatMap(active -> attempts.finish(
                                    active.complete(
                                        AttemptStatus.FAILED,
                                        null,
                                        reason,
                                        0,
                                        0,
                                        now
                                    )
                                ))
                                .map(StartDecision::unavailable);
                        }
                        return attempts.markRunning(running)
                            .flatMap(active -> {
                                var circuit = circuitBreaker.acquire(
                                    circuitKey,
                                    active.attemptId(),
                                    now
                                );
                                if (circuit.replay()) {
                                    return Mono.just(
                                        StartDecision.replay(
                                            active
                                        )
                                    );
                                }
                                if (!circuit.permitted()) {
                                    metrics.recordSemanticBudgetExhaustion(
                                        BudgetType.CIRCUIT_OPEN
                                    );
                                    return attempts.finish(
                                            active.complete(
                                                AttemptStatus.FAILED,
                                                null,
                                                FailureReason.CIRCUIT_OPEN,
                                                0,
                                                0,
                                                now
                                            )
                                        )
                                        .map(StartDecision::unavailable);
                                }
                                return Mono.just(
                                    StartDecision.started(
                                        active,
                                        circuit.permit()
                                    )
                                );
                            });
                    });
            });
    }

    private static void requireBudgetBinding(
        PushSemanticStageAttempt attempt,
        ReservationCommand command
    ) {
        Objects.requireNonNull(command, "budgetCommand");
        if (!attempt.attemptId().equals(command.attemptId())
            || !attempt.semanticBatchId().equals(
            command.semanticBatchId()
        )
            || !attempt.semanticExecutionId().equals(
            command.semanticExecutionId()
        )
            || !attempt.rowEvaluationId().equals(
            command.rowEvaluationId()
        )
            || attempt.taskType() != command.taskType()) {
            throw new IllegalArgumentException(
                "semantic attempt budget binding is invalid"
            );
        }
    }

    private static FailureReason budgetFailure(
        BudgetRejection rejection
    ) {
        return switch (rejection) {
            case EXECUTION_CANCELLED -> FailureReason.CANCELLED;
            case WALL_TIME_EXHAUSTED -> FailureReason.WALL_TIME_EXHAUSTED;
            case PROJECT_CALL_BUDGET_EXHAUSTED ->
                FailureReason.PROJECT_CALL_BUDGET_EXHAUSTED;
            case PROJECT_TOKEN_BUDGET_EXHAUSTED ->
                FailureReason.PROJECT_TOKEN_BUDGET_EXHAUSTED;
            default -> FailureReason.BUDGET_EXHAUSTED;
        };
    }

    private void recordBudgetRejection(BudgetRejection rejection) {
        BudgetType type = switch (rejection) {
            case PROJECT_BUDGET_NOT_CONFIGURED -> BudgetType.PROJECT_CONFIGURATION;
            case PROJECT_CALL_BUDGET_EXHAUSTED -> BudgetType.PROJECT_CALLS;
            case PROJECT_TOKEN_BUDGET_EXHAUSTED -> BudgetType.PROJECT_TOKENS;
            case DIAGNOSTIC_CALL_BUDGET_EXHAUSTED -> BudgetType.DIAGNOSTIC_CALLS;
            case DIAGNOSTIC_TOKEN_BUDGET_EXHAUSTED -> BudgetType.DIAGNOSTIC_TOKENS;
            case EXECUTION_CANCELLED -> null;
            case WALL_TIME_EXHAUSTED -> BudgetType.WALL_TIME;
            case RUN_CALL_BUDGET_EXHAUSTED -> BudgetType.RUN_CALLS;
            case RUN_TOKEN_BUDGET_EXHAUSTED -> BudgetType.RUN_TOKENS;
            case ROW_CALL_BUDGET_EXHAUSTED -> BudgetType.ROW_CALLS;
            case ROW_TOKEN_BUDGET_EXHAUSTED -> BudgetType.ROW_TOKENS;
            case VERIFIER_CALL_BUDGET_EXHAUSTED -> BudgetType.VERIFIER_CALLS;
            case CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED -> BudgetType.CONFIGURABLE_EVALUATOR_CALLS;
            case CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED -> BudgetType.CONFIGURABLE_EVALUATOR_ADMISSION;
        };
        if (type != null) metrics.recordSemanticBudgetExhaustion(type);
    }

    /** Idempotently repairs confirmed exchange telemetry before terminal/replay completion. */
    Mono<Void> recordConfirmedUsage(PushSemanticStageAttempt attempt, int inputTokens, int outputTokens) {
        Objects.requireNonNull(attempt, "attempt");
        if (attempt.status() != AttemptStatus.RUNNING) {
            return Mono.error(new IllegalArgumentException("Usage settlement requires a running attempt"));
        }
        var usage = new SemanticBudgetLedgerPort.UsageTelemetry(attempt.attemptId(), inputTokens, outputTokens);
        return budgets.recordUsage(usage)
            .filter(stored -> stored.attemptId().equals(usage.attemptId())
                && stored.inputTokens() == usage.inputTokens() && stored.outputTokens() == usage.outputTokens())
            .switchIfEmpty(Mono.error(new IllegalStateException("Confirmed semantic usage settlement is unavailable")))
            .then();
    }

    public Mono<PushSemanticStageAttempt> completeSuccess(
        StartedAttempt started,
        String outputFingerprint,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        Objects.requireNonNull(started, "started");
        PushSemanticStageAttempt terminal =
            started.attempt().complete(
                AttemptStatus.COMPLETED,
                outputFingerprint,
                null,
                inputTokens,
                outputTokens,
                now
            );
        return finishAndClose(
            terminal,
            started,
            PermitOutcome.SUCCESS,
            now
        )
            .doOnSuccess(stored -> {
                metrics.recordSemanticStageAttempt(
                    metricTask(stored),
                    OperationStatus.SUCCESS
                );
            });
    }

    public Mono<FailureCompletion> completeFailure(
        StartedAttempt started,
        FailureReason reason,
        int inputTokens,
        int outputTokens,
        boolean microBatchAlreadySplit,
        Instant now
    ) {
        Objects.requireNonNull(started, "started");
        Objects.requireNonNull(reason, "reason");
        if (reason == FailureReason.MODEL_ABSTAINED) {
            return Mono.error(new IllegalArgumentException(
                "model abstention requires its validated output fingerprint"
            ));
        }
        RetryDecision retry = retryPolicy.decide(
            started.attempt(),
            reason,
            microBatchAlreadySplit
        );
        PushSemanticStageAttempt terminal =
            started.attempt().complete(
                retry.failedAttemptStatus(),
                null,
                reason,
                inputTokens,
                outputTokens,
                now
            );
        PermitOutcome circuitOutcome = runtimeFailure(reason)
            ? PermitOutcome.FAILURE
            : PermitOutcome.SUCCESS;
        return finishAndClose(
            terminal,
            started,
            circuitOutcome,
            now
        )
            .doOnSuccess(stored -> {
                recordBudgetExhaustion(reason);
                metrics.recordSemanticStageAttempt(
                    metricTask(stored),
                    metricStatus(stored.status())
                );
            })
            .map(stored -> new FailureCompletion(stored, retry));
    }

    public Mono<PushSemanticStageAttempt> completeAbstained(
        StartedAttempt started,
        String outputFingerprint,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        Objects.requireNonNull(started, "started");
        PushSemanticStageAttempt terminal =
            started.attempt().complete(
                AttemptStatus.ABSTAINED,
                outputFingerprint,
                FailureReason.MODEL_ABSTAINED,
                inputTokens,
                outputTokens,
                now
            );
        return finishAndClose(
            terminal,
            started,
            PermitOutcome.SUCCESS,
            now
        )
            .doOnSuccess(stored -> {
                metrics.recordSemanticStageAttempt(
                    metricTask(stored),
                    OperationStatus.ABSTAIN
                );
            });
    }

    /**
     * Releases a permit when the owning reactive scope is cancelled or exits
     * without a persisted terminal attempt. Repeated cleanup is a replay.
     */
    public Mono<Void> abandon(StartedAttempt started, Instant now) {
        Objects.requireNonNull(started, "started");
        Objects.requireNonNull(now, "now");
        return completeCircuit(started, PermitOutcome.ABANDONED, now);
    }

    /**
     * Repairs a RUNNING attempt after process recovery when its durable stage
     * result is already present. The in-memory circuit permit belonged to the
     * previous process, so recovery persists only the durable terminal fact.
     * Concurrent recovery replays the original completion time only when its
     * immutable identity, output fingerprint and confirmed usage all match.
     * A different terminal outcome is never rewritten as successful recovery.
     */
    public Mono<PushSemanticStageAttempt> recoverCompleted(
        PushSemanticStageAttempt interrupted,
        String outputFingerprint,
        Instant now
    ) {
        return recoverCompleted(
            interrupted,
            outputFingerprint,
            0,
            0,
            now
        );
    }

    public Mono<PushSemanticStageAttempt> recoverCompleted(
        PushSemanticStageAttempt interrupted,
        String outputFingerprint,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        Objects.requireNonNull(interrupted, "interrupted");
        Objects.requireNonNull(outputFingerprint, "outputFingerprint");
        Objects.requireNonNull(now, "now");
        return currentRecoveryAttempt(interrupted).flatMap(current -> {
            if (current.status().terminal()) {
                return matchesCompletedRecovery(current, outputFingerprint, inputTokens, outputTokens)
                    ? Mono.just(current)
                    : Mono.error(new IllegalStateException("semantic completed recovery outcome mismatch"));
            }
            PushSemanticStageAttempt terminal = current.complete(
                AttemptStatus.COMPLETED, outputFingerprint, null,
                inputTokens, outputTokens, now);
            return attempts.finish(terminal)
                .doOnSuccess(stored -> metrics.recordSemanticStageAttempt(metricTask(stored), OperationStatus.SUCCESS))
                .onErrorResume(error -> currentRecoveryAttempt(interrupted)
                    .filter(stored -> matchesCompletedRecovery(stored, outputFingerprint, inputTokens, outputTokens))
                    .switchIfEmpty(Mono.error(error)));
        });
    }

    private static boolean matchesCompletedRecovery(
        PushSemanticStageAttempt current, String outputFingerprint, int inputTokens, int outputTokens
    ) {
        return current.status() == AttemptStatus.COMPLETED
            && outputFingerprint.equals(current.outputFingerprint())
            && inputTokens == current.inputTokens()
            && outputTokens == current.outputTokens();
    }

    /**
     * Terminalizes a RUNNING attempt whose owning process disappeared before
     * a durable stage result was written. Missing output is not proof of no
     * upstream effect. This no-redrive safety correction preserves inference
     * identity and confirmed usage, without authorizing a fresh attempt.
     * Existing terminal outcomes remain immutable.
     */
    public Mono<PushSemanticStageAttempt> recoverInterrupted(
        PushSemanticStageAttempt interrupted,
        Instant now
    ) {
        return recoverInterrupted(interrupted, 0, 0, now);
    }

    public Mono<PushSemanticStageAttempt> recoverInterrupted(
        PushSemanticStageAttempt interrupted,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        Objects.requireNonNull(interrupted, "interrupted");
        Objects.requireNonNull(now, "now");
        return currentRecoveryAttempt(interrupted).flatMap(current -> {
            if (current.status().terminal()) return Mono.just(current);
            PushSemanticStageAttempt terminal = current.complete(
                AttemptStatus.FAILED, null, FailureReason.UNKNOWN_RUNTIME_FAILURE,
                inputTokens, outputTokens, now);
            return attempts.finish(terminal)
                .doOnSuccess(stored -> metrics.recordSemanticStageAttempt(metricTask(stored), OperationStatus.FAILURE))
                .onErrorResume(error -> currentRecoveryAttempt(interrupted)
                    .filter(stored -> stored.status().terminal())
                    .switchIfEmpty(Mono.error(error)));
        });
    }

    private Mono<PushSemanticStageAttempt> currentRecoveryAttempt(PushSemanticStageAttempt expected) {
        return attempts.find(expected.attemptId())
            .filter(current -> current.sameImmutableIdentity(expected))
            .switchIfEmpty(Mono.error(new IllegalStateException("semantic recovery attempt identity mismatch")));
    }

    private Mono<PushSemanticStageAttempt> finishAndClose(
        PushSemanticStageAttempt terminal,
        StartedAttempt started,
        PermitOutcome outcome,
        Instant now
    ) {
        return attempts.finish(terminal)
            .flatMap(stored -> completeCircuit(started, outcome, now)
                .thenReturn(stored))
            .onErrorResume(error -> completeCircuit(
                started,
                PermitOutcome.ABANDONED,
                now
            ).then(Mono.error(error)));
    }

    private Mono<Void> completeCircuit(
        StartedAttempt started,
        PermitOutcome outcome,
        Instant now
    ) {
        return Mono.fromCallable(() -> circuitBreaker.complete(
                started.circuitPermit(),
                outcome,
                now
            ))
            .then();
    }

    private void recordBudgetExhaustion(FailureReason reason) {
        BudgetType type = switch (reason) {
            case PROJECT_CALL_BUDGET_EXHAUSTED -> BudgetType.PROJECT_CALLS;
            case PROJECT_TOKEN_BUDGET_EXHAUSTED -> BudgetType.PROJECT_TOKENS;
            case BUDGET_EXHAUSTED -> BudgetType.OTHER;
            case WALL_TIME_EXHAUSTED -> BudgetType.WALL_TIME;
            case CIRCUIT_OPEN -> BudgetType.CIRCUIT_OPEN;
            default -> null;
        };
        if (type != null) {
            metrics.recordSemanticBudgetExhaustion(type);
        }
    }

    private static boolean runtimeFailure(FailureReason reason) {
        return switch (reason) {
            case TRANSPORT_UNAVAILABLE,
                 TIMEOUT,
                 OUT_OF_MEMORY,
                 CONTEXT_OVERFLOW,
                 TRUNCATED_OUTPUT,
                 UNKNOWN_RUNTIME_FAILURE -> true;
            default -> false;
        };
    }

    private static PushQualityMetricsPort.SemanticTaskType
    metricTask(PushSemanticStageAttempt attempt) {
        return PushQualityMetricsPort.SemanticTaskType.valueOf(
            attempt.taskType().name()
        );
    }

    private static OperationStatus metricStatus(AttemptStatus status) {
        return switch (status) {
            case COMPLETED -> OperationStatus.SUCCESS;
            case ABSTAINED -> OperationStatus.ABSTAIN;
            case INVALID_OUTPUT, REJECTED_BY_VALIDATOR -> OperationStatus.INVALID;
            case RETRYABLE_FAILURE -> OperationStatus.RETRY;
            case FAILED -> OperationStatus.FAILURE;
            case QUEUED, RUNNING -> OperationStatus.UNKNOWN;
        };
    }

    public record StartedAttempt(
        PushSemanticStageAttempt attempt,
        CircuitPermit circuitPermit
    ) {

        public StartedAttempt {
            Objects.requireNonNull(attempt, "attempt");
            Objects.requireNonNull(circuitPermit, "circuitPermit");
            if (attempt.status() != AttemptStatus.RUNNING) {
                throw new IllegalArgumentException(
                    "started semantic attempt must be RUNNING"
                );
            }
        }
    }

    public record StartDecision(
        StartDisposition disposition,
        StartedAttempt startedAttempt,
        PushSemanticStageAttempt terminalOrReplay
    ) {

        private static StartDecision started(
            PushSemanticStageAttempt attempt,
            CircuitPermit permit
        ) {
            return new StartDecision(
                StartDisposition.STARTED,
                new StartedAttempt(attempt, permit),
                null
            );
        }

        private static StartDecision unavailable(
            PushSemanticStageAttempt terminal
        ) {
            return new StartDecision(
                StartDisposition.UNAVAILABLE,
                null,
                terminal
            );
        }

        private static StartDecision replay(
            PushSemanticStageAttempt stored
        ) {
            return new StartDecision(
                StartDisposition.REPLAY,
                null,
                stored
            );
        }
    }

    public record FailureCompletion(
        PushSemanticStageAttempt terminalAttempt,
        RetryDecision retryDecision
    ) {
    }

    public enum StartDisposition {
        STARTED,
        UNAVAILABLE,
        REPLAY
    }
}
