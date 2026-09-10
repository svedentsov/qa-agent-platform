package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PushDatasetTestRunProcessorTest {

    private static final Instant NOW = Instant.parse("2026-08-16T10:00:00Z");

    @Mock
    private PushDatasetTestRunPort port;

    @Mock
    private PushDatasetTestRunService provisioning;

    @Test
    void managedPreparationRecoversAfterFiveMinutesAndTransientFailureDoesNotFailIt() {
        TestRun preparing = org.mockito.Mockito.mock(TestRun.class);
        when(preparing.status()).thenReturn(RunStatus.PREPARING);
        when(preparing.projectId()).thenReturn(UUID.randomUUID());
        when(preparing.id()).thenReturn(UUID.randomUUID());
        when(port.loadRunPlan(preparing.projectId(), preparing.id())).thenReturn(Mono.just(Map.of(
            "provisioningVersion", "push-dataset-provisioning-v1")));
        var recovery = org.mockito.Mockito.mock(PushDatasetTestRunService.class);
        TestRun resumed = org.mockito.Mockito.mock(TestRun.class);
        when(resumed.status()).thenReturn(RunStatus.RUNNING);
        when(recovery.recoverProvisioning(preparing)).thenReturn(Mono.just(resumed), Mono.error(new IllegalStateException("temporary")));
        var processor = new PushDatasetTestRunProcessor(port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW.plusSeconds(3600), ZoneOffset.UTC), recovery);
        StepVerifier.create(processor.process(preparing)).expectNext(true).verifyComplete();
        StepVerifier.create(processor.process(preparing)).expectNext(false).verifyComplete();
        verify(port, org.mockito.Mockito.never()).failRun(any(), any(), anyLong(), any(), any());
    }

    @Test
    void unsupportedPreparationContractFailsImmediatelyWithoutLegacyRecovery() {
        TestRun preparing = org.mockito.Mockito.mock(TestRun.class);
        when(preparing.status()).thenReturn(RunStatus.PREPARING);
        when(preparing.projectId()).thenReturn(UUID.randomUUID());
        when(preparing.id()).thenReturn(UUID.randomUUID());
        when(port.loadRunPlan(preparing.projectId(), preparing.id())).thenReturn(Mono.just(Map.of()));
        UUID projectId = preparing.projectId(), runId = preparing.id();
        when(port.failRun(eq(projectId), eq(runId), anyLong(),
            eq("PUSH_DATASET_PROVISIONING_CONTRACT_UNSUPPORTED"), eq(NOW))).thenReturn(Mono.just(preparing));
        var recovery = org.mockito.Mockito.mock(PushDatasetTestRunService.class);
        var processor = new PushDatasetTestRunProcessor(port, new PushDatasetQualityCalculator(), Clock.fixed(NOW, ZoneOffset.UTC), recovery);
        StepVerifier.create(processor.process(preparing)).expectNext(true).verifyComplete();
        org.mockito.Mockito.verifyNoInteractions(recovery);
    }

    @Test
    void pollingSkipsAStillRunningHeadAndFinalizesTheNextTerminalRun() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID blockedOperationalId = UUID.randomUUID();
        UUID terminalOperationalId = UUID.randomUUID();
        TestRun blocked = run(
            projectId, datasetId, revisionId, UUID.randomUUID(),
            blockedOperationalId
        );
        TestRun terminal = run(
            projectId, datasetId, revisionId, UUID.randomUUID(),
            terminalOperationalId
        );
        when(port.findActiveRuns(64)).thenReturn(Flux.just(blocked, terminal));
        when(port.loadOperationalRun(blockedOperationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                blockedOperationalId, "RUNNING", null, 1, 0, null
            )
        ));
        when(port.loadOperationalRun(terminalOperationalId))
            .thenReturn(Mono.empty());
        when(port.failRun(any(), any(), anyLong(), any(), any()))
            .thenReturn(Mono.just(terminal));
        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), provisioning
        );

        StepVerifier.create(processor.processNext())
            .expectNext(true)
            .verifyComplete();

        verify(port).loadOperationalRun(blockedOperationalId);
        verify(port).loadOperationalRun(terminalOperationalId);
    }

    @Test
    void completesNumericResultsWithoutFabricatingCategoricalDecision() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationalId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        TestRun run = run(projectId, datasetId, revisionId, runId, operationalId);
        RevisionItemSnapshot item = new RevisionItemSnapshot(
            itemId, 1, 1, "Push",
            new PushInput("Title", "Body", "ru-RU", "ANDROID", "PROMO"),
            new Oracle(Decision.PASS, Map.of(
                "READABILITY", new EvaluatorExpectation(
                    Decision.PASS, 0.7, 1.0, List.of()
                )
            )),
            LabelStatus.REVIEWED
        );
        OperationalItemResult result = new OperationalItemResult(
            1, itemId, "PASS", "COMPLETED",
            List.of(new EvaluatorOutput(
                "READABILITY", UUID.randomUUID(), 4, "COMPLETED",
                null, 0.8, null, List.of()
            )), null, NOW
        );
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                operationalId, "COMPLETED", null, 1, 1, NOW
            )
        ));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.just(result));
        when(port.findExactBinding(projectId, runId)).thenReturn(Mono.empty());
        when(port.completeRun(any())).thenReturn(Mono.just(run));
        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), provisioning
        );

        StepVerifier.create(processor.process(run))
            .expectNext(true)
            .verifyComplete();

        ArgumentCaptor<CompleteRunCommand> command = ArgumentCaptor.forClass(
            CompleteRunCommand.class
        );
        verify(port).completeRun(command.capture());
        assertThat(command.getValue().status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(command.getValue().items()).singleElement().satisfies(completed -> {
            assertThat(completed.status()).isEqualTo(ItemStatus.COMPLETED);
            assertThat(completed.predictions().get("READABILITY").decision())
                .isEqualTo(Decision.ABSTAIN);
            assertThat(completed.predictions().get("READABILITY").score())
                .isEqualTo(0.8);
        });
        assertThat(command.getValue().metrics().evaluators().get("READABILITY")
            .scoreMeanAbsoluteError()).isZero();
    }

    @Test
    void exactRunUsesItsIsolatedSystemVerdictForNumericResult() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationalId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        TestRun run = run(projectId, datasetId, revisionId, runId, operationalId);
        RevisionItemSnapshot item = new RevisionItemSnapshot(
            itemId, 1, 1, "Push",
            new PushInput("Title", "Body", "ru-RU", "ANDROID", "PROMO"),
            new Oracle(Decision.REVIEW, Map.of(
                "READABILITY", new EvaluatorExpectation(
                    Decision.REVIEW, null, null, List.of()
                )
            )),
            LabelStatus.ADJUDICATED
        );
        OperationalItemResult result = new OperationalItemResult(
            1, itemId, "REVIEW", "COMPLETED",
            List.of(new EvaluatorOutput(
                "READABILITY", versionId, 7, "COMPLETED",
                null, 0.4, null, List.of()
            )), null, NOW
        );
        ExactEvaluatorBinding binding = new ExactEvaluatorBinding(
            runId, projectId, datasetId, revisionId, "READABILITY",
            versionId, 7, "b".repeat(64), "c".repeat(64),
            "d".repeat(64), NOW.minusSeconds(30)
        );
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                operationalId, "COMPLETED", null, 1, 1, NOW
            )
        ));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.just(result));
        when(port.findExactBinding(projectId, runId)).thenReturn(Mono.just(binding));
        when(port.completeRun(any())).thenReturn(Mono.just(run));

        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), provisioning
        );

        StepVerifier.create(processor.process(run))
            .expectNext(true)
            .verifyComplete();

        ArgumentCaptor<CompleteRunCommand> command = ArgumentCaptor.forClass(
            CompleteRunCommand.class
        );
        verify(port).completeRun(command.capture());
        assertThat(command.getValue().items()).singleElement().satisfies(completed ->
            assertThat(completed.predictions().get("READABILITY").decision())
                .isEqualTo(Decision.REVIEW)
        );
        assertThat(command.getValue().metrics().evaluators().get("READABILITY")
            .exactDecisionMatches()).isEqualTo(1);
    }

    @Test
    void exactRunFailsClosedWhenOperationalOutputVersionDoesNotMatchBinding() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationalId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID expectedVersion = UUID.randomUUID();
        TestRun run = run(projectId, datasetId, revisionId, runId, operationalId);
        RevisionItemSnapshot item = new RevisionItemSnapshot(
            itemId, 1, 1, "Push",
            new PushInput("Title", "Body", "ru-RU", "ANDROID", "PROMO"),
            new Oracle(Decision.PASS, Map.of(
                "READABILITY", new EvaluatorExpectation(
                    Decision.PASS, null, null, List.of()
                )
            )),
            LabelStatus.ADJUDICATED
        );
        OperationalItemResult result = new OperationalItemResult(
            1, itemId, "PASS", "COMPLETED",
            List.of(new EvaluatorOutput(
                "READABILITY", UUID.randomUUID(), 7, "COMPLETED",
                "COMPLIANT", null, null, List.of()
            )), null, NOW
        );
        ExactEvaluatorBinding binding = new ExactEvaluatorBinding(
            runId, projectId, datasetId, revisionId, "READABILITY",
            expectedVersion, 7, "b".repeat(64), "c".repeat(64),
            "d".repeat(64), NOW.minusSeconds(30)
        );
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                operationalId, "COMPLETED", null, 1, 1, NOW
            )
        ));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.just(result));
        when(port.findExactBinding(projectId, runId)).thenReturn(Mono.just(binding));
        when(port.failRun(any(), any(), anyLong(), any(), any()))
            .thenReturn(Mono.just(run));

        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), provisioning
        );

        StepVerifier.create(processor.process(run))
            .expectNext(true)
            .verifyComplete();

        verify(port).failRun(
            eq(projectId), eq(runId), eq(run.revision()),
            eq("PUSH_DATASET_EXACT_EVALUATOR_VERSION_MISMATCH"), eq(NOW)
        );
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(value = {
        "FAILED,DETERMINISTIC_EVALUATION_FAILED,DETERMINISTIC_EVALUATION_FAILED",
        "FAILED,NULL,PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING",
        "COMPLETED,DETERMINISTIC_EVALUATION_FAILED,PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING"
    }, nullValues = "NULL")
    void missingExactOutputPreservesTheUnderlyingTechnicalFailure(
        String status, String auditFailure, String expectedFailure
    ) {
        UUID projectId=UUID.randomUUID(), datasetId=UUID.randomUUID(), revisionId=UUID.randomUUID();
        UUID runId=UUID.randomUUID(), operationalId=UUID.randomUUID(), itemId=UUID.randomUUID();
        TestRun run=run(projectId,datasetId,revisionId,runId,operationalId);
        var item=new RevisionItemSnapshot(itemId,1,1,"Technical item",
            new PushInput("Title","Body","ru-RU","ANDROID","PROMO"),
            new Oracle(Decision.PASS,Map.of("READABILITY",new EvaluatorExpectation(Decision.PASS,null,null,List.of()))),
            LabelStatus.ADJUDICATED);
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(operationalId,status,auditFailure,1,0,NOW)));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.empty());
        when(port.findExactBinding(projectId,runId)).thenReturn(Mono.just(new ExactEvaluatorBinding(
            runId,projectId,datasetId,revisionId,"READABILITY",UUID.randomUUID(),7,
            "b".repeat(64),"c".repeat(64),"d".repeat(64),NOW.minusSeconds(30))));
        when(port.failRun(any(),any(),anyLong(),any(),any())).thenReturn(Mono.just(run));
        var processor=new PushDatasetTestRunProcessor(port,new PushDatasetQualityCalculator(),
            Clock.fixed(NOW,ZoneOffset.UTC),provisioning);

        StepVerifier.create(processor.process(run)).expectNext(true).verifyComplete();

        verify(port).failRun(projectId,runId,run.revision(),expectedFailure,NOW);
        verify(port,org.mockito.Mockito.never()).completeRun(any());
    }

    private static TestRun run(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID runId,
        UUID operationalId
    ) {
        return new TestRun(
            runId, projectId, datasetId, revisionId, null, null,
            operationalId, UUID.randomUUID(), UUID.randomUUID(), 3,
            "a".repeat(64), List.of(), DatasetPurpose.REGRESSION, RunStatus.RUNNING,
            2, 1, 1, 0, 0, null, null,
            NOW.minusSeconds(30), NOW.minusSeconds(20),
            NOW.minusSeconds(20), null, RunTarget.PROFILE
        );
    }
}
