package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator
        .StartDecision;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator
        .StartDisposition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushSemanticStageAttemptExecutorTest {

    private static final Instant NOW =
            Instant.parse("2026-08-11T00:00:00Z");

    @Test
    void completedDurableAttemptReplaysItsExactStoredResult() {
        PushSemanticAgentInvoker invoker = mock(
                PushSemanticAgentInvoker.class
        );
        PushSemanticStageResultReplayPort replays = mock(
                PushSemanticStageResultReplayPort.class
        );
        PushSemanticStageAttemptExecutor executor = executor(
                invoker,
                replays
        );
        PlannedCall call = call();
        PushSemanticBatchAccess access = access();
        PushSemanticStageAttempt stored = storedAttempt(
                call.plannedCallId(),
                access.semanticBatchId(),
                AttemptStatus.COMPLETED,
                1
        );
        UUID stageResultId = UUID.randomUUID();
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.just(
                new PushSemanticStageResultReplayPort.ReplayReference(
                        stageResultId,
                        "9".repeat(64),
                        1
                )
        ));

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                mock(PushSemanticEvaluationCommand.class),
                call,
                access,
                new StartDecision(
                        StartDisposition.REPLAY,
                        null,
                        stored
                )
        ).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.status())
                .isEqualTo(PushSemanticStageReceipt.Status.REPLAYED);
        assertThat(receipt.stageResultId()).isEqualTo(stageResultId);
        assertThat(receipt.outputFingerprint()).isEqualTo("9".repeat(64));
        assertThat(receipt.replay()).isTrue();
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void runningAttemptWithDurableResultIsTerminalizedBeforeReplay() {
        PushSemanticAgentInvoker invoker = mock(
                PushSemanticAgentInvoker.class
        );
        PushSemanticStageResultReplayPort replays = mock(
                PushSemanticStageResultReplayPort.class
        );
        PushSemanticStageRuntimeCoordinator runtime = mock(
                PushSemanticStageRuntimeCoordinator.class
        );
        PushSemanticStageAttemptExecutor executor = executor(
                invoker,
                replays,
                runtime
        );
        PlannedCall call = call();
        PushSemanticBatchAccess access = access();
        PushSemanticStageAttempt stored = storedAttempt(
                call.plannedCallId(),
                access.semanticBatchId(),
                AttemptStatus.RUNNING,
                1
        );
        PushSemanticStageAttempt recovered = storedAttempt(
                call.plannedCallId(),
                access.semanticBatchId(),
                AttemptStatus.COMPLETED,
                1
        );
        UUID stageResultId = UUID.randomUUID();
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.just(
                new PushSemanticStageResultReplayPort.ReplayReference(
                        stageResultId,
                        "9".repeat(64),
                        1
                )
        ));
        when(runtime.recoverCompleted(
                stored,
                "9".repeat(64),
                NOW
        )).thenReturn(Mono.just(recovered));

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                mock(PushSemanticEvaluationCommand.class),
                call,
                access,
                new StartDecision(
                        StartDisposition.REPLAY,
                        null,
                        stored
                )
        ).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.status())
                .isEqualTo(PushSemanticStageReceipt.Status.REPLAYED);
        verify(runtime).recoverCompleted(
                stored,
                "9".repeat(64),
                NOW
        );
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void exhaustedAbandonedAttemptFailsClosedWithoutThirdCall() {
        PushSemanticAgentInvoker invoker = mock(
                PushSemanticAgentInvoker.class
        );
        PushSemanticStageResultReplayPort replays = mock(
                PushSemanticStageResultReplayPort.class
        );
        PushSemanticStageRuntimeCoordinator runtime = mock(
                PushSemanticStageRuntimeCoordinator.class
        );
        PushSemanticStageAttemptExecutor executor = executor(
                invoker,
                replays,
                runtime
        );
        PlannedCall call = call();
        PushSemanticBatchAccess access = access();
        PushSemanticStageAttempt stored = storedAttempt(
                call.plannedCallId(),
                access.semanticBatchId(),
                AttemptStatus.RUNNING,
                PushSemanticRetryPolicy.MAX_ATTEMPTS
        );
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.empty());
        PushSemanticStageAttempt terminalized = storedAttempt(
                call.plannedCallId(),
                access.semanticBatchId(),
                AttemptStatus.RETRYABLE_FAILURE,
                PushSemanticRetryPolicy.MAX_ATTEMPTS
        );
        when(runtime.recoverInterrupted(stored, NOW))
                .thenReturn(Mono.just(terminalized));

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                mock(PushSemanticEvaluationCommand.class),
                call,
                access,
                new StartDecision(
                        StartDisposition.REPLAY,
                        null,
                        stored
                )
        ).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.status())
                .isEqualTo(PushSemanticStageReceipt.Status.FAILED);
        assertThat(receipt.failureCode())
                .isEqualTo("SEMANTIC_STAGE_REPLAY_REQUIRES_REVIEW");
        verify(runtime).recoverInterrupted(stored, NOW);
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void groundingValidationRejectionUsesTheBoundedSchemaRetry() {
        var reason = PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_PROVIDER_OUTPUT_REJECTED_VALIDATION"
        );
        PushSemanticStageAttempt running = storedAttempt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                AttemptStatus.RUNNING,
                1
        );

        var decision = new PushSemanticRetryPolicy().decide(
                running,
                reason,
                false
        );

        assertThat(reason).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(decision.retry()).isTrue();
        assertThat(decision.nextAttemptNumber()).isEqualTo(2);
        assertThat(decision.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);
    }

    private static PushSemanticStageAttemptExecutor executor(
            PushSemanticAgentInvoker invoker,
            PushSemanticStageResultReplayPort replays
    ) {
        return executor(
                invoker,
                replays,
                mock(PushSemanticStageRuntimeCoordinator.class)
        );
    }

    private static PushSemanticStageAttemptExecutor executor(
            PushSemanticAgentInvoker invoker,
            PushSemanticStageResultReplayPort replays,
            PushSemanticStageRuntimeCoordinator runtime
    ) {
        return new PushSemanticStageAttemptExecutor(
                invoker,
                runtime,
                mock(PushSemanticStageReceiptMapper.class),
                replays,
                Clock.fixed(
                        NOW,
                        ZoneOffset.UTC
                )
        );
    }

    private static PlannedCall call() {
        PlannedCall call = mock(PlannedCall.class);
        when(call.plannedCallId()).thenReturn(UUID.randomUUID());
        when(call.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        return call;
    }

    private static PushSemanticBatchAccess access() {
        PushSemanticBatchAccess access = mock(
                PushSemanticBatchAccess.class
        );
        when(access.semanticBatchId()).thenReturn(UUID.randomUUID());
        when(access.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        return access;
    }

    private static PushSemanticStageAttempt storedAttempt(
            UUID attemptId,
            UUID semanticBatchId,
            AttemptStatus status,
            int attemptNumber
    ) {
        PushSemanticStageAttempt attempt = mock(
                PushSemanticStageAttempt.class
        );
        when(attempt.attemptId()).thenReturn(attemptId);
        when(attempt.semanticExecutionId()).thenReturn(attemptId);
        when(attempt.semanticBatchId()).thenReturn(semanticBatchId);
        when(attempt.status()).thenReturn(status);
        when(attempt.attemptNumber()).thenReturn(attemptNumber);
        return attempt;
    }
}
