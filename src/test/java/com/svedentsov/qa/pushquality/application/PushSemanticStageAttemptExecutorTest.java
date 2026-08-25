package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator
        .StartDecision;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator
        .StartDisposition;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator
        .StartedAttempt;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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
    void authoritativeEvaluatorAttributionDoesNotInterceptOtherSemanticTasks() {
        PushSemanticStageRuntimeCoordinator runtime = mock(
                PushSemanticStageRuntimeCoordinator.class
        );
        PushEvaluatorUsageAttributionPort attributions = mock(
                PushEvaluatorUsageAttributionPort.class
        );
        when(attributions.authoritativeProducer()).thenReturn(true);
        PushSemanticStageAttemptExecutor executor =
                new PushSemanticStageAttemptExecutor(
                        mock(PushSemanticAgentInvoker.class),
                        runtime,
                        mock(PushSemanticStageReceiptMapper.class),
                        mock(PushSemanticStageResultReplayPort.class),
                        attributions,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        PushSemanticEvaluationCommand evaluation = mock(
                PushSemanticEvaluationCommand.class
        );
        PlannedCall planned = mock(PlannedCall.class);
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        PushSemanticStageAttempt running = mock(
                PushSemanticStageAttempt.class
        );
        StartedAttempt started = mock(StartedAttempt.class);
        when(started.attempt()).thenReturn(running);
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(
                PushSemanticStageReceipt.Status.STORED
        );
        when(receipt.outputFingerprint()).thenReturn("b".repeat(64));
        when(runtime.completeSuccess(
                started, "b".repeat(64), 0, 0, NOW
        )).thenReturn(Mono.just(running));

        assertThat(executor.finishAttempt(
                evaluation, planned, access, started, receipt
        ).block()).isSameAs(receipt);

        org.mockito.Mockito.verify(attributions, org.mockito.Mockito.never())
                .recordExactCall(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(runtime).completeSuccess(
                started, "b".repeat(64), 0, 0, NOW
        );
    }

    @Test
    void persistsExactInputBindingBeforeTerminalAttemptTransition() {
        PushSemanticStageRuntimeCoordinator runtime = mock(
                PushSemanticStageRuntimeCoordinator.class
        );
        PushEvaluatorUsageAttributionPort attributions = mock(
                PushEvaluatorUsageAttributionPort.class
        );
        when(attributions.authoritativeProducer()).thenReturn(true);
        PushSemanticStageAttemptExecutor executor =
                new PushSemanticStageAttemptExecutor(
                        mock(PushSemanticAgentInvoker.class),
                        runtime,
                        mock(PushSemanticStageReceiptMapper.class),
                        mock(PushSemanticStageResultReplayPort.class),
                        attributions,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String evaluatorCode = "TOV_NUMBER_NOUN_AGREEMENT";
        var evaluation = mock(
                PushConfigurableEvaluatorExecutionContext
                        .EvaluationCommand.class
        );
        when(evaluation.projectId()).thenReturn(projectId);
        when(evaluation.runId()).thenReturn(runId);
        ConfigurableEvaluatorItem item = mock(
                ConfigurableEvaluatorItem.class
        );
        when(item.ruleCode()).thenReturn(EvaluatorRuleCode.of(
                evaluatorCode,
                EvaluatorRuleGroup.GENERAL
        ));
        ConfigurableEvaluatorTaskInput input = mock(
                ConfigurableEvaluatorTaskInput.class
        );
        when(input.items()).thenReturn(List.of(item));
        when(input.evaluatorVersion()).thenReturn(
                "evaluator-version:" + versionId + ":28"
        );
        var batchCommand = mock(
                PushSemanticBatchService.CreateSemanticBatchCommand.class
        );
        when(batchCommand.taskInput()).thenReturn(input);
        PlannedCall planned = mock(PlannedCall.class);
        when(planned.batchCommand()).thenReturn(batchCommand);
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        when(access.semanticBatchId()).thenReturn(batchId);
        PushSemanticStageAttempt running = mock(
                PushSemanticStageAttempt.class
        );
        when(running.attemptId()).thenReturn(attemptId);
        when(running.evaluatorVersionId()).thenReturn(versionId);
        StartedAttempt started = mock(StartedAttempt.class);
        when(started.attempt()).thenReturn(running);
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(
                PushSemanticStageReceipt.Status.STORED
        );
        when(receipt.outputFingerprint()).thenReturn("a".repeat(64));
        when(attributions.recordExactCall(
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.just(
                new PushEvaluatorUsageAttributionPort.WriteResult(
                        PushEvaluatorUsageAttributionPort
                                .WriteDisposition.STORED,
                        true,
                        0,
                        0
                )
        ));
        when(runtime.completeSuccess(
                started,
                "a".repeat(64),
                0,
                0,
                NOW
        )).thenReturn(Mono.just(running));

        assertThat(executor.finishAttempt(
                evaluation,
                planned,
                access,
                started,
                receipt
        ).block()).isSameAs(receipt);

        ArgumentCaptor<PushEvaluatorUsageAttributionPort.Command> command =
                ArgumentCaptor.forClass(
                        PushEvaluatorUsageAttributionPort.Command.class
                );
        var ordered = org.mockito.Mockito.inOrder(attributions, runtime);
        ordered.verify(attributions).recordExactCall(command.capture());
        ordered.verify(runtime).completeSuccess(
                started,
                "a".repeat(64),
                0,
                0,
                NOW
        );
        assertThat(command.getValue()).satisfies(value -> {
            assertThat(value.projectId()).isEqualTo(projectId);
            assertThat(value.runId()).isEqualTo(runId);
            assertThat(value.semanticBatchId()).isEqualTo(batchId);
            assertThat(value.attemptId()).isEqualTo(attemptId);
            assertThat(value.evaluatorCode()).isEqualTo(evaluatorCode);
            assertThat(value.exactEvaluatorVersionId())
                    .isEqualTo(versionId);
        });
    }

    @Test
    void reservesAndPersistsTheSameSharedEvaluatorSetAroundOneAttempt() {
        PushSemanticStageRuntimeCoordinator runtime = mock(
                PushSemanticStageRuntimeCoordinator.class
        );
        PushEvaluatorUsageAttributionPort attributions = mock(
                PushEvaluatorUsageAttributionPort.class
        );
        when(attributions.authoritativeProducer()).thenReturn(true);
        PushSemanticStageAttemptExecutor executor =
                new PushSemanticStageAttemptExecutor(
                        mock(PushSemanticAgentInvoker.class),
                        runtime,
                        mock(PushSemanticStageReceiptMapper.class),
                        mock(PushSemanticStageResultReplayPort.class),
                        attributions,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        var evaluation = mock(
                PushConfigurableEvaluatorExecutionContext
                        .EvaluationCommand.class
        );
        when(evaluation.projectId()).thenReturn(projectId);
        when(evaluation.runId()).thenReturn(runId);

        ConfigurableEvaluatorItem second = mock(
                ConfigurableEvaluatorItem.class
        );
        when(second.ruleCode()).thenReturn(EvaluatorRuleCode.of(
                "TOV_NUMBER_NOUN_AGREEMENT",
                EvaluatorRuleGroup.GENERAL
        ));
        ConfigurableEvaluatorItem first = mock(
                ConfigurableEvaluatorItem.class
        );
        when(first.ruleCode()).thenReturn(EvaluatorRuleCode.of(
                "TOV_INFORMATION_ORDER",
                EvaluatorRuleGroup.GENERAL
        ));
        ConfigurableEvaluatorTaskInput input = mock(
                ConfigurableEvaluatorTaskInput.class
        );
        when(input.items()).thenReturn(List.of(second, first));
        when(input.evaluatorVersion()).thenReturn(
                "evaluator-set:" + "a".repeat(64)
        );
        var batchCommand = mock(
                PushSemanticBatchService.CreateSemanticBatchCommand.class
        );
        when(batchCommand.taskInput()).thenReturn(input);
        PlannedCall planned = mock(PlannedCall.class);
        when(planned.batchCommand()).thenReturn(batchCommand);
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        when(access.semanticBatchId()).thenReturn(batchId);
        PushSemanticStageAttempt running = mock(
                PushSemanticStageAttempt.class
        );
        when(running.attemptId()).thenReturn(attemptId);
        when(running.evaluatorVersionId()).thenReturn(null);
        StartedAttempt started = mock(StartedAttempt.class);
        when(started.attempt()).thenReturn(running);
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(
                PushSemanticStageReceipt.Status.STORED
        );
        when(receipt.outputFingerprint()).thenReturn("c".repeat(64));
        when(attributions.reserveSharedCall(
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.empty());
        when(attributions.recordSharedCall(
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.just(
                new PushEvaluatorUsageAttributionPort.WriteResult(
                        PushEvaluatorUsageAttributionPort
                                .WriteDisposition.STORED,
                        true,
                        120,
                        30
                )
        ));
        when(runtime.completeSuccess(
                started,
                "c".repeat(64),
                120,
                30,
                NOW
        )).thenReturn(Mono.just(running));

        executor.reserveUsageAttribution(
                evaluation, planned, access, running
        ).block();
        assertThat(executor.finishAttempt(
                evaluation, planned, access, started, receipt
        ).block()).isSameAs(receipt);

        ArgumentCaptor<PushEvaluatorUsageAttributionPort.SharedCommand>
                reservation = ArgumentCaptor.forClass(
                PushEvaluatorUsageAttributionPort.SharedCommand.class
        );
        ArgumentCaptor<PushEvaluatorUsageAttributionPort.SharedCommand>
                attribution = ArgumentCaptor.forClass(
                PushEvaluatorUsageAttributionPort.SharedCommand.class
        );
        var ordered = org.mockito.Mockito.inOrder(attributions, runtime);
        ordered.verify(attributions).reserveSharedCall(
                reservation.capture()
        );
        ordered.verify(attributions).recordSharedCall(
                attribution.capture()
        );
        ordered.verify(runtime).completeSuccess(
                started,
                "c".repeat(64),
                120,
                30,
                NOW
        );
        assertThat(reservation.getValue())
                .isEqualTo(attribution.getValue());
        assertThat(reservation.getValue()).satisfies(value -> {
            assertThat(value.projectId()).isEqualTo(projectId);
            assertThat(value.runId()).isEqualTo(runId);
            assertThat(value.semanticBatchId()).isEqualTo(batchId);
            assertThat(value.attemptId()).isEqualTo(attemptId);
            assertThat(value.evaluatorCodes()).containsExactly(
                    "TOV_INFORMATION_ORDER",
                    "TOV_NUMBER_NOUN_AGREEMENT"
            );
        });
        verify(attributions, never()).recordExactCall(
                org.mockito.ArgumentMatchers.any()
        );
    }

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
                0,
                0,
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
                0,
                0,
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
        when(runtime.recoverInterrupted(stored, 0, 0, NOW))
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
        verify(runtime).recoverInterrupted(stored, 0, 0, NOW);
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

    @Test
    void exactValidatorDiagnosticsRetainTheirBoundedFailureTaxonomy() {
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_PROVIDER_OUTPUT_REJECTED_"
                        + "EVALUATOR_EVIDENCE_SCORE_CONTRACT_REJECTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_PROVIDER_OUTPUT_REJECTED_"
                        + "EVALUATOR_REASON_SENTENCE_FORM_REJECTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_CODE_MISMATCH"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .REFERENCE_OWNERSHIP_VIOLATION
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_"
                        + "LANGUAGE_SOURCE_FRAGMENT_MISMATCH"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_"
                        + "INVALID_INITIAL_CASE_CORRECTION"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_REASON_NOT_RUSSIAN"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_REASON_TOO_SHORT"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_"
                        + "REASON_SENTENCE_FORM_INVALID"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_"
                        + "PERSONALIZATION_REASON_SCORE_MISMATCH"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                         .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "CONFIGURABLE_EVALUATOR_REASON_SCORE_MISMATCH"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + "EVALUATOR_REASON_COEFFICIENTS_MISSING"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        for (String diagnostic : List.of(
            PushSemanticFormatFitFormulaProjector.COEFFICIENTS_MISSING,
            PushSemanticFormatFitFormulaProjector.COEFFICIENTS_AMBIGUOUS,
            PushSemanticFormatFitFormulaProjector
                .COEFFICIENT_VALUE_OUT_OF_RANGE,
            PushSemanticFormatFitFormulaProjector
                .COEFFICIENT_PRECISION_INVALID,
            PushSemanticFormatFitFormulaProjector.TOTAL_MISSING,
            PushSemanticFormatFitFormulaProjector.TOTAL_AMBIGUOUS,
            PushSemanticFormatFitFormulaProjector.FORMULA_SCORE_NOT_ALLOWED
        )) {
            String failureCode =
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_" + diagnostic;
            assertThat(failureCode).hasSizeLessThanOrEqualTo(80);
            assertThat(PushSemanticStageAttemptExecutor.failureReason(
                failureCode
            )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                    .SCHEMA_OUTPUT_INVALID
            );
        }
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_"
                        + PushProductScenarioOutputInvariant.DIAGNOSTIC
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_OUTPUT_REJECTED_GROUNDING_"
                        + "QUOTE_OCCURRENCE_MISSING"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .INVENTED_EVIDENCE_OR_LITERAL
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_EXECUTION_REJECTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticStageReceiptMapper.RESULT_INVALID
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );

        var retry = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        1
                ),
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID,
                false
        );
        assertThat(retry.retry()).isTrue();
        assertThat(retry.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var bounded = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        PushSemanticRetryPolicy.MAX_ATTEMPTS
                ),
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID,
                false
        );
        assertThat(bounded.retry()).isFalse();
        assertThat(bounded.nextAttemptNumber()).isNull();
        assertThat(bounded.failedAttemptStatus())
                .isEqualTo(AttemptStatus.INVALID_OUTPUT);

        var occurrenceRetry = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        1
                ),
                PushSemanticStageAttempt.FailureReason
                        .INVENTED_EVIDENCE_OR_LITERAL,
                false
        );
        assertThat(occurrenceRetry.retry()).isTrue();
        assertThat(occurrenceRetry.failedAttemptStatus())
                .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);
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
