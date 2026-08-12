package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker.Command;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker.CircuitKey;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.FailureReason;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator.StartDecision;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator.StartDisposition;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator.StartedAttempt;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlannedCall;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Shared durable attempt/retry/circuit lifecycle for every semantic stage.
 */
@Component
public final class PushSemanticStageAttemptExecutor {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushSemanticStageAttemptExecutor.class
    );

    private static final String RESULT_INVALID =
        PushSemanticStageReceiptMapper.RESULT_INVALID;
    private static final String INVOCATION_FAILED =
        "SEMANTIC_INITIAL_INVOCATION_FAILED";
    private static final String ATTEMPT_UNAVAILABLE =
        "SEMANTIC_STAGE_ATTEMPT_UNAVAILABLE";
    private static final String ATTEMPT_FINALIZATION_FAILED =
        "SEMANTIC_STAGE_ATTEMPT_FINALIZATION_FAILED";
    private static final String CIRCUIT_UNAVAILABLE =
        "SEMANTIC_STAGE_CIRCUIT_UNAVAILABLE";
    private static final String BUDGET_UNAVAILABLE =
        "SEMANTIC_STAGE_BUDGET_EXHAUSTED";
    private static final String WALL_TIME_UNAVAILABLE =
        "SEMANTIC_STAGE_WALL_TIME_EXHAUSTED";
    private static final String REPLAY_REQUIRES_REVIEW =
        "SEMANTIC_STAGE_REPLAY_REQUIRES_REVIEW";

    private final PushSemanticAgentInvoker invoker;
    private final PushSemanticStageRuntimeCoordinator runtime;
    private final PushSemanticStageReceiptMapper receipts;
    private final PushSemanticStageResultReplayPort replays;
    private final Clock clock;

    @Autowired
    public PushSemanticStageAttemptExecutor(
        PushSemanticAgentInvoker invoker,
        PushSemanticStageRuntimeCoordinator runtime,
        PushSemanticStageReceiptMapper receipts,
        PushSemanticStageResultReplayPort replays
    ) {
        this(invoker, runtime, receipts, replays, Clock.systemUTC());
    }

    PushSemanticStageAttemptExecutor(
        PushSemanticAgentInvoker invoker,
        PushSemanticStageRuntimeCoordinator runtime,
        PushSemanticStageReceiptMapper receipts,
        PushSemanticStageResultReplayPort replays,
        Clock clock
    ) {
        this.invoker = Objects.requireNonNull(invoker, "invoker");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.receipts = Objects.requireNonNull(receipts, "receipts");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    Mono<PushSemanticStageReceipt> execute(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access
    ) {
        return invokeAttempt(evaluation, call, access, 1);
    }

    private Mono<PushSemanticStageReceipt> invokeAttempt(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        int attemptNumber
    ) {
        return Mono.defer(() -> {
            if (!validAccess(evaluation, call, access)) {
                return Mono.just(PushSemanticStageReceipt.failed(
                    call,
                    access,
                    RESULT_INVALID,
                    false
                ));
            }
            PushSemanticStageAttempt queued = queuedAttempt(
                evaluation,
                call,
                access,
                attemptNumber,
                clock.instant()
            );
            String runtimeFingerprint =
                access.versions().modelFingerprint();
            return runtime.queueAndStart(
                    queued,
                    new SemanticBudgetLedgerPort.ReservationCommand(
                        evaluation.projectId(),
                        evaluation.runId(),
                        evaluation.rowEvaluationId(),
                        queued.semanticBatchId(),
                        queued.semanticExecutionId(),
                        queued.attemptId(),
                        queued.taskType(),
                        call.estimatedInputTokens(),
                        call.maxOutputTokens()
                    ),
                    new CircuitKey(
                        runtimeFingerprint,
                        access.versions().modelFingerprint()
                    ),
                    clock.instant()
                )
                .flatMap(decision -> invokeStarted(
                    evaluation,
                    call,
                    access,
                    decision
                ))
                .onErrorResume(error -> {
                    LOGGER.warn(
                        "Semantic stage attempt could not start for task {}",
                        call.taskType(),
                        error
                    );
                    return Mono.just(PushSemanticStageReceipt.failed(
                        call,
                        access,
                        ATTEMPT_UNAVAILABLE,
                        true
                    ));
                });
        });
    }

    private Mono<PushSemanticStageReceipt> invokeStarted(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        StartDecision decision
    ) {
        if (decision == null) {
            return Mono.just(PushSemanticStageReceipt.failed(
                call,
                access,
                ATTEMPT_UNAVAILABLE,
                true
            ));
        }
        if (decision.disposition() == StartDisposition.UNAVAILABLE) {
            return Mono.just(PushSemanticStageReceipt.failed(
                call,
                access,
                unavailableFailureCode(decision),
                false
            ));
        }
        if (decision.disposition() == StartDisposition.REPLAY) {
            return replayOrRetry(
                evaluation,
                call,
                access,
                decision
            );
        }
        StartedAttempt started = decision.startedAttempt();
        if (started == null) {
            return Mono.just(PushSemanticStageReceipt.failed(
                call,
                access,
                ATTEMPT_UNAVAILABLE,
                false
            ));
        }
        return Mono.usingWhen(
            Mono.just(started),
            active -> invokeWithinPermit(
                evaluation,
                call,
                access,
                active
            ),
            this::abandonStarted,
            (active, ignored) -> abandonStarted(active),
            this::abandonStarted
        );
    }

    Mono<PushSemanticStageReceipt> replayOrRetry(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        StartDecision decision
    ) {
        PushSemanticStageAttempt stored = decision.terminalOrReplay();
        if (stored == null) {
            return replayFailure(call, access);
        }
        return replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
            )
            .flatMap(reference -> terminalizeRecoveredResult(
                stored,
                reference.outputFingerprint()
            )
                .thenReturn(PushSemanticStageReceipt.replayed(
                    call,
                    access,
                    reference.stageResultId(),
                    reference.outputFingerprint()
                )))
            .switchIfEmpty(Mono.defer(() -> retryAbandoned(
                evaluation,
                call,
                access,
                stored
            )))
            .onErrorResume(error -> {
                LOGGER.warn(
                    "Persisted semantic stage replay is unavailable for task {}",
                    call.taskType(),
                    error
                );
                return replayFailure(call, access);
            });
    }

    private Mono<PushSemanticStageReceipt> retryAbandoned(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        PushSemanticStageAttempt stored
    ) {
        return terminalizeInterrupted(stored).flatMap(terminalized -> {
            if (terminalized.attemptNumber()
                >= PushSemanticRetryPolicy.MAX_ATTEMPTS
                || terminalized.status() != AttemptStatus.QUEUED
                && terminalized.status()
                != AttemptStatus.RETRYABLE_FAILURE) {
                return replayFailure(call, access);
            }
            int nextAttempt = terminalized.attemptNumber() + 1;
            PlannedCall retryCall = freshRetryCall(call, nextAttempt);
            return invokeAttempt(
                evaluation,
                retryCall,
                access,
                nextAttempt
            );
        });
    }

    private Mono<PushSemanticStageAttempt> terminalizeRecoveredResult(
        PushSemanticStageAttempt stored,
        String outputFingerprint
    ) {
        return stored.status() == AttemptStatus.RUNNING
            ? runtime.recoverCompleted(
            stored,
            outputFingerprint,
            clock.instant()
        )
            : Mono.just(stored);
    }

    private Mono<PushSemanticStageAttempt> terminalizeInterrupted(
        PushSemanticStageAttempt stored
    ) {
        return stored.status() == AttemptStatus.RUNNING
            ? runtime.recoverInterrupted(stored, clock.instant())
            : Mono.just(stored);
    }

    private static Mono<PushSemanticStageReceipt> replayFailure(
        PlannedCall call,
        PushSemanticBatchAccess access
    ) {
        return Mono.just(PushSemanticStageReceipt.failed(
            call,
            access,
            REPLAY_REQUIRES_REVIEW,
            false
        ));
    }

    private Mono<PushSemanticStageReceipt> invokeWithinPermit(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        StartedAttempt started
    ) {
        if (!call.plannedCallId().equals(started.attempt().attemptId())
            || !call.plannedCallId().equals(
            started.attempt().semanticExecutionId()
        )) {
            return Mono.just(PushSemanticStageReceipt.failed(
                call,
                access,
                ATTEMPT_UNAVAILABLE,
                false
            ));
        }
        return invoker.invoke(new Command(
                evaluation.approvalId(),
                call.plannedCallId(),
                access,
                evaluation.semanticCachePolicy()
            ))
            .map(result -> receipts.map(call, access, result))
            .onErrorReturn(PushSemanticStageReceipt.failed(
                call,
                access,
                INVOCATION_FAILED,
                true
            ))
            .flatMap(receipt -> finishAttempt(
                evaluation,
                call,
                access,
                started,
                receipt
            )
                .onErrorReturn(PushSemanticStageReceipt.failed(
                    call,
                    access,
                    ATTEMPT_FINALIZATION_FAILED,
                    true
                )));
    }

    private Mono<Void> abandonStarted(StartedAttempt started) {
        return runtime.abandon(started, clock.instant());
    }

    private Mono<PushSemanticStageReceipt> finishAttempt(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        StartedAttempt started,
        PushSemanticStageReceipt receipt
    ) {
        Instant completedAt = clock.instant();
        if (receipt.status()
            == PushSemanticStageReceipt.Status.STORED) {
            return runtime.completeSuccess(
                    started,
                    receipt.outputFingerprint(),
                    receipt.inputTokens(),
                    receipt.outputTokens(),
                    completedAt
                )
                .thenReturn(receipt);
        }
        return runtime.completeFailure(
                started,
                failureReason(receipt.failureCode()),
                receipt.inputTokens(),
                receipt.outputTokens(),
                false,
                completedAt
            )
            .flatMap(completion -> {
                var decision = completion.retryDecision();
                if (!decision.retry()) {
                    return Mono.just(PushSemanticStageReceipt.failed(
                        call,
                        access,
                        receipt.failureCode(),
                        false,
                        receipt.inputTokens(),
                        receipt.outputTokens()
                    ));
                }
                int nextAttempt = decision.nextAttemptNumber();
                PlannedCall retryCall = freshRetryCall(
                    call,
                    nextAttempt
                );
                return Mono.delay(decision.backoff())
                    .then(invokeAttempt(
                        evaluation,
                        retryCall,
                        access,
                        nextAttempt
                    ));
            });
    }

    private static String unavailableFailureCode(StartDecision decision) {
        PushSemanticStageAttempt terminal = decision.terminalOrReplay();
        if (terminal == null || terminal.failureReason() == null) {
            return CIRCUIT_UNAVAILABLE;
        }
        return switch (terminal.failureReason()) {
            case BUDGET_EXHAUSTED -> BUDGET_UNAVAILABLE;
            case WALL_TIME_EXHAUSTED -> WALL_TIME_UNAVAILABLE;
            default -> CIRCUIT_UNAVAILABLE;
        };
    }

    private static PushSemanticStageAttempt queuedAttempt(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access,
        int attemptNumber,
        Instant queuedAt
    ) {
        PushSemanticBatchVersions versions = access.versions();
        return new PushSemanticStageAttempt(
            call.plannedCallId(),
            access.semanticBatchId(),
            call.plannedCallId(),
            evaluation.rowEvaluationId(),
            call.taskType(),
            null,
            attemptNumber,
            AttemptStatus.QUEUED,
            versions.modelFingerprint(),
            versions.promptVersion(),
            versions.rubricVersion(),
            versions.outputSchemaVersion(),
            access.taskInputFingerprint(),
            null,
            null,
            0,
            0,
            0,
            queuedAt,
            null
        );
    }

    private static boolean validAccess(
        PushSemanticEvaluationCommand evaluation,
        PlannedCall call,
        PushSemanticBatchAccess access
    ) {
        if (evaluation instanceof PushConfigurableEvaluatorExecutionContext
            .EvaluationCommand configurable) {
            return PushConfigurableEvaluatorExecutionContext.validAccess(
                configurable,
                call,
                access
            );
        }
        return false;
    }

    private static PlannedCall freshRetryCall(
        PlannedCall call,
        int attemptNumber
    ) {
        UUID retryExecutionId = PushStableIds.forFact(
            call.plannedCallId(),
            PushSemanticRetryPolicy.VERSION,
            Integer.toString(attemptNumber)
        );
        return new PlannedCall(
            retryExecutionId,
            call.sequence(),
            call.taskType(),
            call.dependency(),
            call.batchCommand(),
            call.estimatedInputTokens(),
            call.maxOutputTokens(),
            call.reservedTokens()
        );
    }

    static FailureReason failureReason(String failureCode) {
        if (failureCode != null && failureCode.startsWith(
            "SEMANTIC_PROVIDER_RESPONSE_REJECTED_"
        )) {
            String violation = failureCode.substring(
                "SEMANTIC_PROVIDER_RESPONSE_REJECTED_".length()
            );
            return switch (violation) {
                case "REQUEST_CAPABILITY_MISSING" -> FailureReason.CAPABILITY_MISMATCH;
                case "PROVIDER_ERROR_PRESENT" -> FailureReason.TRANSPORT_UNAVAILABLE;
                case "CONTINUATION_PRESENT",
                     "GENERATION_LIMIT_REACHED" -> FailureReason.TRUNCATED_OUTPUT;
                case "PROVIDER_ENVELOPE_INVALID",
                     "DONE_REASON_INVALID",
                     "FINAL_MESSAGE_INVALID",
                     "FINAL_CONTENT_INVALID",
                     "FINAL_CONTENT_EMPTY",
                     "FINAL_CONTENT_EMPTY_AFTER_REASONING",
                     "FINAL_CONTENT_TOO_LARGE" -> FailureReason.SCHEMA_OUTPUT_INVALID;
                case "MODEL_MISMATCH",
                     "TOOL_CHANNEL_PRESENT",
                     "NON_FINAL_CHANNEL_PRESENT" -> FailureReason.SECURITY_VIOLATION;
                default -> FailureReason.SECURITY_VIOLATION;
            };
        }
        if (failureCode != null && failureCode.startsWith(
            "SEMANTIC_PROVIDER_OUTPUT_REJECTED_"
        )) {
            String violation = failureCode.substring(
                "SEMANTIC_PROVIDER_OUTPUT_REJECTED_".length()
            );
            return "TASK_BINDING_MISMATCH".equals(violation)
                ? FailureReason.CROSS_TASK_SCHEMA
                : FailureReason.SCHEMA_OUTPUT_INVALID;
        }
        return switch (failureCode) {
            case "SEMANTIC_PROVIDER_TIMEOUT" -> FailureReason.TIMEOUT;
            case "SEMANTIC_PROVIDER_UNAVAILABLE" -> FailureReason.TRANSPORT_UNAVAILABLE;
            case "SEMANTIC_PROVIDER_RESPONSE_TOO_LARGE" -> FailureReason.TRUNCATED_OUTPUT;
            case "SEMANTIC_PROVIDER_OUTPUT_REJECTED",
                 "SEMANTIC_EXECUTION_REJECTED",
                 RESULT_INVALID -> FailureReason.SECURITY_VIOLATION;
            case CIRCUIT_UNAVAILABLE -> FailureReason.CIRCUIT_OPEN;
            case BUDGET_UNAVAILABLE -> FailureReason.BUDGET_EXHAUSTED;
            case WALL_TIME_UNAVAILABLE -> FailureReason.WALL_TIME_EXHAUSTED;
            default -> FailureReason.UNKNOWN_RUNTIME_FAILURE;
        };
    }
}
