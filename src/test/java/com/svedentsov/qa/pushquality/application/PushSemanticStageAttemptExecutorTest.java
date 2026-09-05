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
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StageDependency;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
                        lineage(),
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

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"true,false", "false,false", "true,true"})
    void persistsExactInputBindingBeforeTerminalAttemptTransition(boolean confirmed, boolean ledgerFailure) {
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
                        lineage(),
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
                        confirmed,
                        0,
                        0
                )
        ));
        if (confirmed) when(runtime.recordConfirmedUsage(running,0,0)).thenReturn(ledgerFailure
            ? Mono.error(new IllegalStateException("OFFLINE_LEDGER_FAILURE")) : Mono.empty());
        when(runtime.completeSuccess(
                started,
                "a".repeat(64),
                0,
                0,
                NOW
        )).thenReturn(Mono.just(running));

        if (ledgerFailure) {
            org.assertj.core.api.Assertions.assertThatThrownBy(()->executor.finishAttempt(evaluation,planned,access,started,receipt).block())
                .hasMessageContaining("OFFLINE_LEDGER_FAILURE");
            verify(runtime,never()).completeSuccess(started,"a".repeat(64),0,0,NOW);
            return;
        }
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
        if (confirmed) ordered.verify(runtime).recordConfirmedUsage(running,0,0);
        else verify(runtime,never()).recordConfirmedUsage(running,0,0);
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
        var subjectLineage = mock(PushEvaluatorAttemptLineagePort.class);
        when(subjectLineage.reserve(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());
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
                        subjectLineage,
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
        UUID rowEvaluationId = UUID.randomUUID();
        when(evaluation.rowEvaluationId()).thenReturn(rowEvaluationId);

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
        when(first.itemRef()).thenReturn("item-first");
        when(first.contentHash()).thenReturn("d".repeat(64));
        when(second.itemRef()).thenReturn("item-second");
        when(second.contentHash()).thenReturn("d".repeat(64));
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
        when(runtime.recordConfirmedUsage(running,120,30)).thenReturn(Mono.empty());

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
        var ordered = org.mockito.Mockito.inOrder(attributions, subjectLineage, runtime);
        ordered.verify(attributions).reserveSharedCall(
                reservation.capture()
        );
        var subjects = ArgumentCaptor.forClass(PushEvaluatorAttemptLineagePort.Reservation.class);
        ordered.verify(subjectLineage).reserve(subjects.capture());
        assertThat(subjects.getValue()).isEqualTo(new PushEvaluatorAttemptLineagePort.Reservation(
            projectId,runId,batchId,attemptId,List.of(
                new PushEvaluatorAttemptLineagePort.Subject(rowEvaluationId,"TOV_NUMBER_NOUN_AGREEMENT","item-second","d".repeat(64)),
                new PushEvaluatorAttemptLineagePort.Subject(rowEvaluationId,"TOV_INFORMATION_ORDER","item-first","d".repeat(64)))));
        ordered.verify(attributions).recordSharedCall(
                attribution.capture()
        );
        ordered.verify(runtime).recordConfirmedUsage(running,120,30);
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
                evaluation(),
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
                evaluation(),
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
        when(invoker.recoverStoredResponse(
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.empty());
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
        when(terminalized.failureReason()).thenReturn(
                PushSemanticStageAttempt.FailureReason
                        .UNKNOWN_RUNTIME_FAILURE
        );
        when(runtime.recoverInterrupted(stored, 0, 0, NOW))
                .thenReturn(Mono.just(terminalized));

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                evaluation(),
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

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void interruptedLegacyUnknownNeverCreatesFreshAttemptOrReservation(int interruptedAttempt) {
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
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        UUID originalAttemptId = UUID.randomUUID();
        String contentHash = "1".repeat(64);
        String configFingerprint = "2".repeat(64);
        Instant retentionDeadline = NOW.plusSeconds(3_600);
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                contentHash,
                "Заголовок",
                "Описание",
                List.of(),
                List.of(),
                null
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        EvaluatorRuleGroup.GENERAL,
                        "evaluator-version:" + evaluatorVersionId + ":1",
                        List.of(new ConfigurableEvaluatorItem(
                                content.itemRef(),
                                contentHash,
                                EvaluatorRuleCode.of(
                                        "TOV_EMOJI_SEMANTIC_FIT",
                                        EvaluatorRuleGroup.GENERAL
                                ),
                                content,
                                List.of(new EvidenceSpan(
                                        SemanticContentField.TITLE,
                                        0,
                                        9,
                                        "Заголовок"
                                )),
                                List.of()
                        )),
                        null,
                        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                );
        PushSemanticBatchVersions versions = versions();
        var batchCommand = new PushSemanticBatchService
                .CreateSemanticBatchCommand(
                        projectId,
                        runId,
                        EvaluationSubjectType.BATCH_RUN,
                        runId,
                        input,
                        configFingerprint,
                        versions,
                        retentionDeadline
                );
        PlannedCall call = new PlannedCall(
                originalAttemptId,
                1,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                StageDependency.INITIAL_CONTENT,
                batchCommand,
                100,
                12288,
                12388
        );
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                projectId,
                runId,
                EvaluationSubjectType.BATCH_RUN,
                runId,
                batchId,
                UUID.randomUUID(),
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                configFingerprint,
                PushSemanticTaskInputFingerprint.digest(input),
                versions,
                retentionDeadline,
                List.of(new ExpectedReference(
                        content.itemRef(),
                        contentHash,
                        null
                ))
        );
        when(invoker.recoverStoredResponse(
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.empty());
        var evaluation = mock(
                PushConfigurableEvaluatorExecutionContext
                        .EvaluationCommand.class
        );
        when(evaluation.projectId()).thenReturn(projectId);
        when(evaluation.runId()).thenReturn(runId);
        when(evaluation.rowEvaluationId()).thenReturn(rowEvaluationId);
        when(evaluation.evaluationSubjectType()).thenReturn(
                EvaluationSubjectType.BATCH_RUN
        );
        when(evaluation.evaluationSubjectId()).thenReturn(runId);
        when(evaluation.configFingerprint()).thenReturn(configFingerprint);
        when(evaluation.item()).thenReturn(content);
        when(evaluation.taskVersions()).thenReturn(Map.of(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                versions
        ));
        when(evaluation.retentionDeadline()).thenReturn(retentionDeadline);
        when(evaluation.approvalId()).thenReturn(UUID.randomUUID());
        when(evaluation.semanticCachePolicy()).thenReturn(
            com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy.ALLOW_REUSE);
        PushSemanticStageAttempt stored = storedAttempt(
                originalAttemptId,
                batchId,
                AttemptStatus.RUNNING,
                interruptedAttempt
        );
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.empty());
        PushSemanticStageAttempt terminalized = storedAttempt(
                originalAttemptId,
                batchId,
                AttemptStatus.RETRYABLE_FAILURE,
                interruptedAttempt
        );
        when(terminalized.failureReason()).thenReturn(
                PushSemanticStageAttempt.FailureReason
                        .UNKNOWN_RUNTIME_FAILURE
        );
        when(runtime.recoverInterrupted(stored, 0, 0, NOW))
                .thenReturn(Mono.just(terminalized));
        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                evaluation,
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
        assertThat(receipt.failureCode()).isEqualTo("SEMANTIC_STAGE_REPLAY_REQUIRES_REVIEW");
        assertThat(receipt.retryable()).isFalse();
        verify(runtime, never()).queueAndStart(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(runtime).recoverInterrupted(stored, 0, 0, NOW);
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void recoveredExhaustedOutputFailureDoesNotResumeThirdAttempt() {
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
                AttemptStatus.INVALID_OUTPUT,
                PushSemanticRetryPolicy.MAX_OUTPUT_CONTRACT_ATTEMPTS
        );
        when(stored.failureReason()).thenReturn(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.empty());

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                evaluation(),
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
        verify(runtime, never()).recoverInterrupted(stored, 0, 0, NOW);
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void ordinaryFailedUnknownAttemptNeverResumesAsInterruptedRecovery() {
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
                AttemptStatus.FAILED,
                1
        );
        when(stored.failureReason()).thenReturn(
                PushSemanticStageAttempt.FailureReason
                        .UNKNOWN_RUNTIME_FAILURE
        );
        when(replays.find(
                access,
                stored.semanticExecutionId(),
                stored.attemptId()
        )).thenReturn(Mono.empty());

        PushSemanticStageReceipt receipt = executor.replayOrRetry(
                evaluation(),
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
        verify(runtime, never()).recoverInterrupted(stored, 0, 0, NOW);
        verify(runtime, never()).queueAndStart(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()
        );
        verify(invoker, never()).invoke(
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void schemaValidationRejectionGetsOneFreshRetry() {
        var reason = PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.providerOutput(
                        PushSemanticTaskOutputDecoder.DecodeViolation
                                .DTO_MAPPING_REJECTED
                )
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
    void legacyFailurePrefixesAreNotReclassifiedAsCurrentDiagnostics() {
        for (String failureCode : List.of(
                "SEMANTIC_PROVIDER_RESPONSE_REJECTED_PROVIDER_ERROR_PRESENT",
                "SEMANTIC_PROVIDER_OUTPUT_REJECTED_VALIDATION",
                "SEMANTIC_OUTPUT_REJECTED_REFERENCE_CONFIGURABLE_EVALUATOR_REASON_NOT_RUSSIAN",
                "SEMANTIC_OUTPUT_REJECTED_GROUNDING_QUOTE_OCCURRENCE_MISSING"
        )) {
            assertThat(PushSemanticStageAttemptExecutor.failureReason(
                failureCode
            )).isEqualTo(
                PushSemanticStageAttempt.FailureReason.UNKNOWN_RUNTIME_FAILURE
            );
        }
    }

    @Test
    void exactValidatorDiagnosticsRetainTheirBoundedFailureTaxonomy() {
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.providerOutput(
                    PushSemanticTaskOutputDecoder.DecodeViolation
                        .EVALUATOR_EVIDENCE_SCORE_CONTRACT_REJECTED
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.providerOutput(
                    PushSemanticTaskOutputDecoder.DecodeViolation
                        .EVALUATOR_REASON_SENTENCE_FORM_REJECTED
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_CODE_MISMATCH"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .REFERENCE_OWNERSHIP_VIOLATION
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_"
                        + "LANGUAGE_SOURCE_FRAGMENT_MISMATCH"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_"
                        + "INVALID_INITIAL_CASE_CORRECTION"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_REASON_NOT_RUSSIAN"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_REASON_TOO_SHORT"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_"
                        + "REASON_SENTENCE_FORM_INVALID"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_"
                        + "PERSONALIZATION_REASON_SCORE_MISMATCH"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                         .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "CONFIGURABLE_EVALUATOR_REASON_SCORE_MISMATCH"
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        for (String diagnostic : List.of(
            "PERSONALIZATION_SIGNAL_COUNT_MISMATCH",
            PushMessageSpecificityDecisionTableInvariant.DIAGNOSTIC,
            PushPartCoherenceOutputInvariant.COEFFICIENTS_MISSING,
            PushPartCoherenceOutputInvariant.COEFFICIENTS_AMBIGUOUS,
            PushPartCoherenceOutputInvariant.COEFFICIENT_OUT_OF_RANGE,
            PushPartCoherenceOutputInvariant.COEFFICIENT_PRECISION_INVALID
        )) {
            String failureCode = PushSemanticFailureCodes.reference(
                diagnostic
            );
            assertThat(failureCode).hasSizeLessThanOrEqualTo(80);
            assertThat(PushSemanticStageAttemptExecutor.failureReason(
                failureCode
            )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                    .SCHEMA_OUTPUT_INVALID
            );
        }
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    "EVALUATOR_REASON_COEFFICIENTS_MISSING"
                )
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
            PushSemanticFormatFitFormulaProjector.FORMULA_SCORE_NOT_ALLOWED,
            PushSemanticFormatFitFormulaProjector
                .EVIDENCE_SOURCE_UNAVAILABLE
        )) {
            String failureCode = PushSemanticFailureCodes.reference(
                diagnostic
            );
            assertThat(failureCode).hasSizeLessThanOrEqualTo(80);
            assertThat(PushSemanticStageAttemptExecutor.failureReason(
                failureCode
            )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                    .SCHEMA_OUTPUT_INVALID
            );
        }
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.reference(
                    PushProductScenarioOutputInvariant.DIAGNOSTIC
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticFailureCodes.grounding(
                    PushEvidenceGroundingValidator.GroundingViolation
                        .QUOTE_OCCURRENCE_MISSING
                )
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .INVENTED_EVIDENCE_OR_LITERAL
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_EXECUTION_REJECTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .UNKNOWN_RUNTIME_FAILURE
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                PushSemanticStageReceiptMapper.RESULT_INVALID
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_STAGE_PROJECT_CALL_BUDGET_EXHAUSTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .PROJECT_CALL_BUDGET_EXHAUSTED
        );
        assertThat(PushSemanticStageAttemptExecutor.failureReason(
                "SEMANTIC_STAGE_PROJECT_TOKEN_BUDGET_EXHAUSTED"
        )).isEqualTo(
                PushSemanticStageAttempt.FailureReason
                        .PROJECT_TOKEN_BUDGET_EXHAUSTED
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
        assertThat(retry.nextAttemptNumber()).isEqualTo(2);
        assertThat(retry.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var bounded = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        PushSemanticRetryPolicy
                                .MAX_OUTPUT_CONTRACT_ATTEMPTS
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
        assertThat(occurrenceRetry.nextAttemptNumber()).isEqualTo(2);
        assertThat(occurrenceRetry.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var secondOccurrenceRetry = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        2
                ),
                PushSemanticStageAttempt.FailureReason
                        .INVENTED_EVIDENCE_OR_LITERAL,
                false
        );
        assertThat(secondOccurrenceRetry.retry()).isTrue();
        assertThat(secondOccurrenceRetry.nextAttemptNumber()).isEqualTo(3);
        assertThat(secondOccurrenceRetry.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var exhaustedOccurrence = new PushSemanticRetryPolicy().decide(
                storedAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        AttemptStatus.RUNNING,
                        PushSemanticRetryPolicy
                                .MAX_GROUNDING_REPAIR_ATTEMPTS
                ),
                PushSemanticStageAttempt.FailureReason
                        .INVENTED_EVIDENCE_OR_LITERAL,
                false
        );
        assertThat(exhaustedOccurrence.retry()).isFalse();
        assertThat(exhaustedOccurrence.nextAttemptNumber()).isNull();
        assertThat(exhaustedOccurrence.failedAttemptStatus())
                .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);
    }

    @Test
    void retriesOnlyFailuresThatCanChangeWithoutHiddenPromptRepair() {
        PushSemanticRetryPolicy policy = new PushSemanticRetryPolicy();
        for (PushSemanticStageAttempt.FailureReason reason : List.of(
            PushSemanticStageAttempt.FailureReason.TRANSPORT_UNAVAILABLE,
            PushSemanticStageAttempt.FailureReason.TIMEOUT,
            PushSemanticStageAttempt.FailureReason.TRUNCATED_OUTPUT,
            PushSemanticStageAttempt.FailureReason.SCHEMA_OUTPUT_INVALID,
            PushSemanticStageAttempt.FailureReason.MISSING_RESULT,
            PushSemanticStageAttempt.FailureReason
                .INVENTED_EVIDENCE_OR_LITERAL
        )) {
            var decision = policy.decide(
                storedAttempt(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    AttemptStatus.RUNNING,
                    1
                ),
                reason,
                false
            );
            assertThat(decision.retry()).as(reason.name()).isTrue();
            assertThat(decision.nextAttemptNumber())
                .as(reason.name())
                .isEqualTo(2);
        }

        for (PushSemanticStageAttempt.FailureReason reason : List.of(
            PushSemanticStageAttempt.FailureReason
                .REFERENCE_OWNERSHIP_VIOLATION
        )) {
            var decision = policy.decide(
                storedAttempt(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    AttemptStatus.RUNNING,
                    1
                ),
                reason,
                false
            );
            assertThat(decision.retry()).as(reason.name()).isFalse();
            assertThat(decision.nextAttemptNumber()).as(reason.name()).isNull();
        }
    }

    @Test
    void interruptedAttemptAppliesExactSavedResponseAndReReadsDurableStageWithoutFreshAttempt() {
        var invoker = mock(PushSemanticAgentInvoker.class);
        var replays = mock(PushSemanticStageResultReplayPort.class);
        var runtime = mock(PushSemanticStageRuntimeCoordinator.class);
        var executor = new PushSemanticStageAttemptExecutor(invoker, runtime, new PushSemanticStageReceiptMapper(),
            replays, mock(PushEvaluatorUsageAttributionPort.class), lineage(), Clock.fixed(NOW, ZoneOffset.UTC));
        var call = call();
        var access = access();
        when(access.expectedReferences()).thenReturn(List.of(mock(ExpectedReference.class)));
        var stored = storedAttempt(call.plannedCallId(), access.semanticBatchId(), AttemptStatus.RUNNING, 2);
        var completed = storedAttempt(call.plannedCallId(), access.semanticBatchId(), AttemptStatus.COMPLETED, 2);
        UUID resultId = UUID.randomUUID();
        String fingerprint = "9".repeat(64);
        when(replays.find(access, stored.semanticExecutionId(), stored.attemptId())).thenReturn(Mono.empty(),
            Mono.just(new PushSemanticStageResultReplayPort.ReplayReference(resultId, fingerprint, 1)));
        var recoveredAnswer = PushSemanticAgentInvoker.Result.succeeded(new PushSemanticAgentInvoker.SuccessDetails(
                call.plannedCallId(), access.semanticBatchId(), access.taskType(), resultId, fingerprint, 1, false,
                fingerprint, fingerprint, fingerprint, true, PushSemanticAgentInvoker.TokenUsage.confirmed(7, 3),
                com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus.MISS, fingerprint, null, null));
        when(invoker.recoverStoredResponse(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.just(recoveredAnswer));
        when(runtime.recoverCompleted(stored, fingerprint, 0, 0, NOW)).thenReturn(Mono.just(completed));

        var result = executor.replayOrRetry(evaluation(), call, access,
            new StartDecision(StartDisposition.REPLAY, null, stored)).block();
        assertThat(result.status()).isEqualTo(PushSemanticStageReceipt.Status.REPLAYED);
        assertThat(result.stageResultId()).isEqualTo(resultId);
        var command = ArgumentCaptor.forClass(PushSemanticAgentInvoker.Command.class);
        verify(invoker).recoverStoredResponse(command.capture());
        assertThat(command.getValue().semanticExecutionId()).isEqualTo(stored.semanticExecutionId());
        assertThat(command.getValue().attemptNumber()).isEqualTo(2);
        verify(replays, org.mockito.Mockito.times(2)).find(access, stored.semanticExecutionId(), stored.attemptId());
        verify(invoker, never()).invoke(org.mockito.ArgumentMatchers.any());
        verify(runtime, never()).queueAndStart(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(runtime, never()).recoverInterrupted(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SEMANTIC_PROVIDER_TIMEOUT", "SEMANTIC_PROVIDER_UNAVAILABLE"})
    void ambiguousTransportDoesNotAuthorizeImmediateRedispatch(String code) {
        var invoker = mock(PushSemanticAgentInvoker.class);
        var runtime = mock(PushSemanticStageRuntimeCoordinator.class);
        var executor = executor(invoker, mock(PushSemanticStageResultReplayPort.class), runtime);
        var call = call();
        var access = access();
        var running = storedAttempt(call.plannedCallId(), access.semanticBatchId(), AttemptStatus.RUNNING, 1);
        var started = mock(StartedAttempt.class);
        when(started.attempt()).thenReturn(running);
        var unknown = PushSemanticStageAttempt.FailureReason.UNKNOWN_RUNTIME_FAILURE;
        var completion = new PushSemanticStageRuntimeCoordinator.FailureCompletion(
                storedAttempt(call.plannedCallId(), access.semanticBatchId(), AttemptStatus.FAILED, 1),
                new PushSemanticRetryPolicy().decide(running, unknown, false));
        when(runtime.completeFailure(started, unknown, 0, 0, false, NOW)).thenReturn(Mono.just(completion));
        var result = executor.finishAttempt(evaluation(), call, access, started,
            PushSemanticStageReceipt.failed(call, access, code, true)).block();
        assertThat(result.failureCode()).isEqualTo(
            PushSemanticFailureCodes.unknownRuntime(
                PushSemanticFailureCodes.RuntimePhase.INVOKE,
                PushSemanticFailureCodes.Confirmation.UNCONFIRMED,
                PushSemanticFailureCodes.Confirmation.UNCONFIRMED
            )
        );
        assertThat(result.retryable()).isFalse();
        verify(runtime).completeFailure(started, unknown, 0, 0, false, NOW);
        verify(invoker, never()).invoke(org.mockito.ArgumentMatchers.any());
        verify(runtime, never()).queueAndStart(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void immutableFailedOutcomeIsNotReinterpretedAsSuccessfulEvenWhenTypedOutputExists() {
        var invoker = mock(PushSemanticAgentInvoker.class);
        var replays = mock(PushSemanticStageResultReplayPort.class);
        var call = call();
        var access = access();
        var failed = storedAttempt(call.plannedCallId(), access.semanticBatchId(), AttemptStatus.FAILED, 1);
        when(replays.find(access, failed.semanticExecutionId(), failed.attemptId())).thenReturn(Mono.just(
            new PushSemanticStageResultReplayPort.ReplayReference(UUID.randomUUID(), "9".repeat(64), 1)));
        var result = executor(invoker, replays).replayOrRetry(evaluation(), call, access,
            new StartDecision(StartDisposition.REPLAY, null, failed)).block();
        assertThat(result.status()).isEqualTo(PushSemanticStageReceipt.Status.FAILED);
        assertThat(result.retryable()).isFalse();
        verify(invoker, never()).invoke(org.mockito.ArgumentMatchers.any());
        verify(invoker, never()).recoverStoredResponse(org.mockito.ArgumentMatchers.any());
    }

    private static PushSemanticEvaluationCommand evaluation() {
        var evaluation = mock(PushSemanticEvaluationCommand.class);
        when(evaluation.approvalId()).thenReturn(UUID.randomUUID());
        when(evaluation.semanticCachePolicy()).thenReturn(
            com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy.ALLOW_REUSE);
        return evaluation;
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
                mock(PushEvaluatorUsageAttributionPort.class),
                lineage(),
                Clock.fixed(
                        NOW,
                        ZoneOffset.UTC
                )
        );
    }

    private static PushEvaluatorAttemptLineagePort lineage() {
        return new PushEvaluatorAttemptLineagePort() {
            @Override
            public Mono<Void> reserve(Reservation reservation) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> record(ValidatedSemanticStageResultWrite write) {
                return Mono.empty();
            }

            @Override
            public Mono<PushSemanticBatchMetadataPort.StageMetadataWriteResult>
                    publishWithMembership(
                    ValidatedSemanticStageResultWrite write,
                    Mono<PushSemanticBatchMetadataPort.StageMetadataWriteResult>
                            publication
            ) {
                return publication.flatMap(result -> record(write)
                        .thenReturn(result));
            }
        };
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
        if (status == AttemptStatus.COMPLETED) when(attempt.outputFingerprint()).thenReturn("9".repeat(64));
        return attempt;
    }

    private static PushSemanticBatchVersions versions() {
        return new PushSemanticBatchVersions(
                "profile-v1",
                "prompt-v1",
                "3".repeat(64),
                "rubric-v1",
                "4".repeat(64),
                "schema-v1",
                "5".repeat(64),
                "capability-v1",
                "6".repeat(64),
                "sanitizer-v1",
                "references-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        null
                )
        );
    }
}
