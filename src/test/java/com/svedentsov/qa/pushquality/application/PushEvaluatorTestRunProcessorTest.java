package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort.Lease;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticEvaluation;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus.*;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority.ADVISORY;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus.UNAVAILABLE;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Common input/selector/projector; deterministic worker ports, no model or workstation service. */
class PushEvaluatorTestRunProcessorTest {
    private static final Instant NOW=Instant.parse("2026-09-07T01:00:00Z");
    private static final UUID RUN=id(30),EXECUTION_ITEM=id(31);
    private final PushEvaluatorDiagnosticFixture fixture=new PushEvaluatorDiagnosticFixture();
    private final PushEvaluatorTestWorkPort work=mock(PushEvaluatorTestWorkPort.class);
    private final PushEvaluatorTestRunPort jobs=mock(PushEvaluatorTestRunPort.class);
    private final PushEvaluatorTestOperationalPort operational=mock(PushEvaluatorTestOperationalPort.class);
    private final PushEvaluatorTestCompletionPort completion=mock(PushEvaluatorTestCompletionPort.class);
    private final PushEvaluatorTestCancellationPort cancellation=mock(PushEvaluatorTestCancellationPort.class);
    private final PushArtifactStorePort artifacts=mock(PushArtifactStorePort.class);
    private final PushRecipientHasher recipients=mock(PushRecipientHasher.class);
    private final PushEvaluatorProjectReferenceResolver refs=mock(PushEvaluatorProjectReferenceResolver.class);
    private final PushSemanticOllamaCapabilityProbe probe=mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport=mock(PushSemanticTransportConfigurationPort.class);
    private final PushConfigurableEvaluatorExecutionService evaluator=mock(PushConfigurableEvaluatorExecutionService.class);
    private final AtomicReference<Snapshot> state=new AtomicReference<>();
    private final AtomicReference<String> input=new AtomicReference<>("{\"title\":\"Предложение\",\"body\":\"Узнайте об условиях предложения\"}");
    private Lease lease;
    private PushEvaluatorTestDependencies dependencies;
    private PushEvaluatorTestRunProcessor processor;

    @BeforeEach void setup() {
        when(refs.resolveMaterialManifest(any(),any())).thenReturn(Mono.just(List.of()));
        when(refs.resolveMaterial(any(),any(),any())).thenReturn(Mono.just(PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty()));
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision("fixture-v1",true,List.of(),"d".repeat(64))));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1",180000,10000,262144));
        var resolver=fixture.dependencies(refs,probe,transport);
        var material=fixture.material(); dependencies=resolver.capture(material,fixture.version).block();
        state.set(new Snapshot(new Job(RUN,PROJECT,DATASET,REVISION,material,dependencies,"a".repeat(64),"CALIBRATION",SelectionMode.SELECTED,null,1,1,
            Status.PREPARING,1,"fixture-actor",NOW,NOW,null),List.of(new SelectedItem(EXECUTION_ITEM,ITEM,1,17,1,ItemStatus.QUEUED,1,null,null,null))));
        lease=new Lease(PROJECT,RUN,"fixture-worker",id(32),NOW,NOW.plusSeconds(300));
        when(work.claimNext(anyString(),any())).thenReturn(Mono.just(lease));
        when(work.requireOwned(lease)).thenAnswer(ignored->Mono.just(state.get()));
        when(work.renew(eq(lease),any())).thenReturn(Mono.just(true));
        when(work.release(lease)).thenReturn(Mono.empty());
        when(work.nextItem(lease)).thenAnswer(ignored->{
            if (state.get().items().getFirst().status()==ItemStatus.QUEUED) transition(Status.RUNNING,ItemStatus.RUNNING,null);
            return state.get().items().getFirst().status()==ItemStatus.RUNNING?Mono.just(state.get().items().getFirst()):Mono.empty();
        });
        when(jobs.loadInputs(PROJECT,RUN)).thenAnswer(ignored->Flux.just(new SelectedInput(state.get().items().getFirst(),input.get())));
        when(operational.find(PROJECT,RUN)).thenReturn(Mono.empty());
        when(operational.bootstrap(any())).thenAnswer(invocation->Mono.just(invocation.getArgument(0,PushEvaluatorTestOperationalPort.Bootstrap.class).runtime()));
        when(artifacts.stageNormalizedRow(eq(PROJECT),eq(RUN),eq(lease.token()),eq(EXECUTION_ITEM),any())).thenReturn(
            Mono.just(new PushEvaluationPorts.StoredArtifact("pushquality://projects/"+PROJECT+"/runs/"+RUN+"/normalized/"+EXECUTION_ITEM,"b".repeat(64),100)));
        when(artifacts.promoteStagedNormalizedRows(PROJECT,RUN,lease.token(),List.of(EXECUTION_ITEM))).thenReturn(Mono.just(Set.of(EXECUTION_ITEM)));
        when(artifacts.deleteStagedNormalizedRows(PROJECT,RUN,lease.token(),List.of(EXECUTION_ITEM))).thenReturn(Mono.empty());
        when(artifacts.readNormalizedRow(PROJECT,RUN,EXECUTION_ITEM)).thenReturn(Mono.just(
            new PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(),JsonMapper.builder().build()).prepare(
                new com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot(PROJECT,DATASET,REVISION,ITEM,17,1,input.get())).normalized()));
        when(recipients.hash(eq(PROJECT),nullable(String.class))).thenReturn(null);
        when(evaluator.evaluate(any(),any(),any(),eq(ADVISORY))).thenReturn(Mono.just(new EvaluationResult(SemanticEvaluation.notRequested(),null,List.of())));
        when(completion.complete(eq(lease),any(),nullable(EvaluatorResultEnvelope.class),nullable(String.class))).thenAnswer(invocation->{
            transition(invocation.getArgument(3)==null?Status.COMPLETED:Status.FAILED,
                invocation.getArgument(3)==null?ItemStatus.COMPLETED:ItemStatus.FAILED,invocation.getArgument(3)); return Mono.just(state.get());
        });
        when(completion.failRemaining(eq(lease),anyString())).thenAnswer(invocation->{transition(Status.FAILED,ItemStatus.FAILED,invocation.getArgument(1)); return Mono.just(state.get());});
        when(completion.reconcile(lease)).thenAnswer(ignored->Mono.just(state.get()));
        when(cancellation.reconcile(lease)).thenAnswer(ignored->{transition(Status.CANCELLED,ItemStatus.CANCELLED,null); return Mono.just(state.get());});
        processor=new PushEvaluatorTestRunProcessor(work,jobs,operational,completion,cancellation,
            new PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(),JsonMapper.builder().findAndAddModules().build()),
            artifacts,recipients,fixture.catalog,resolver,refs,new PushConfigurableEvaluatorSelector(),evaluator,fixture.contracts,
            mock(PushWorkerLeaseMetricsPort.class),Clock.fixed(NOW,ZoneOffset.UTC));
        clearInvocations(fixture.catalog,refs,probe,transport);
    }

    @Test void exactSavedVersionUsesCommonExecutorPrivateArtifactsAndCanonicalDiagnosticResult() {
        var outcome=processor.processNext().block(Duration.ofSeconds(10));
        assertThat(outcome.status()).isEqualTo(COMPLETED);
        var command=ArgumentCaptor.forClass(EvaluationCommand.class);
        verify(evaluator).evaluate(command.capture(),any(),any(),eq(ADVISORY));
        assertThat(command.getValue().savedVersionMaterial()).isEqualTo(state.get().job().material());
        assertThat(command.getValue().evaluatorPublication()).isNull();
        assertThat(command.getValue().item().itemRef()).isEqualTo(EXECUTION_ITEM.toString());
        assertThat(command.getValue().rowEvaluationId()).isEqualTo(PushEvaluatorTestRuntimeSnapshot.evaluationId(EXECUTION_ITEM));
        assertThat(command.getValue().configFingerprint()).isEqualTo(dependencies.fingerprint());
        var bootstrap=ArgumentCaptor.forClass(PushEvaluatorTestOperationalPort.Bootstrap.class);
        verify(operational).bootstrap(bootstrap.capture());
        assertThat(bootstrap.getValue().inputs().getFirst().recipientHmac()).isNull();
        var envelope=ArgumentCaptor.forClass(EvaluatorResultEnvelope.class);
        verify(completion).complete(eq(lease),any(),envelope.capture(),eq("EVALUATOR_MECHANISM_NOT_CONFIGURED"));
        assertThat(envelope.getValue().status()).isEqualTo(UNAVAILABLE);
        assertThat(envelope.getValue().evaluatorVersionId()).isEqualTo(VERSION);
        assertThat(envelope.getValue().decisionAuthority()).isNotEqualTo("DECISION_ELIGIBLE");
        verify(work).release(lease); verify(recipients).hash(PROJECT,null);
        assertThat(bootstrap.getValue().toString()).doesNotContain("Предложение",PROMPT);
    }

    @Test void noQueuedWorkHasNoDependenciesArtifactsOrExecution() {
        when(work.claimNext(anyString(),any())).thenReturn(Mono.empty());
        assertThat(processor.processNext().block()).isNull();
        verifyNoInteractions(jobs,operational,artifacts,evaluator,probe,completion);
    }

    @Test void terminalCancellationOnlyReconcilesWithoutReadingPrivateInput() {
        transition(Status.CANCELLED,ItemStatus.CANCELLED,null);
        assertThat(processor.processNext().block().value().job().status()).isEqualTo(Status.CANCELLED);
        verify(cancellation).reconcile(lease); verifyNoInteractions(jobs,operational,artifacts,evaluator,probe,completion);
    }

    @Test void requestedCancellationBypassesMissingSourceExpiredRuntimeAndUnavailableModel() {
        transition(Status.CANCEL_REQUESTED,ItemStatus.RUNNING,null);
        when(jobs.loadInputs(PROJECT,RUN)).thenReturn(Flux.error(new AssertionError("Source must not be read")));
        when(probe.probe()).thenReturn(Mono.error(new AssertionError("Model must not be probed")));
        when(operational.find(PROJECT,RUN)).thenReturn(Mono.error(new AssertionError("Private runtime must not be loaded")));
        assertThat(processor.processNext().block().value().job().status()).isEqualTo(Status.CANCELLED);
        verify(cancellation).reconcile(lease);
        verifyNoInteractions(jobs,operational,artifacts,evaluator,probe,refs,fixture.catalog,completion,recipients);
    }

    @Test void cancellationRacingSourceFailureUsesMetadataReconciliation() {
        when(jobs.loadInputs(PROJECT,RUN)).thenAnswer(ignored->{
            transition(Status.CANCEL_REQUESTED,ItemStatus.RUNNING,null);
            return Flux.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"TEST_SELECTED_INPUT_UNAVAILABLE"));
        });
        assertThat(processor.processNext().block().value().job().status()).isEqualTo(Status.CANCELLED);
        verify(cancellation).reconcile(lease); verifyNoInteractions(completion,operational,artifacts,evaluator,probe);
    }

    @Test void cancellationSettlementFailureRemainsRecoverableWithoutFailureProjection() {
        transition(Status.CANCEL_REQUESTED,ItemStatus.RUNNING,null);
        doReturn(Mono.error(new IllegalStateException("TEST_CANCEL_ACCOUNTING_UNAVAILABLE"))).when(cancellation).reconcile(lease);
        assertThat(processor.processNext().block().status()).isEqualTo(FAILED);
        assertThat(state.get().job().status()).isEqualTo(Status.CANCEL_REQUESTED);
        verifyNoInteractions(jobs,operational,artifacts,evaluator,probe,completion); verify(work).release(lease);
    }

    @Test void maskedOrEncryptedSourceNeverStagesOrInvokes() {
        input.set("{\"title\":\"PRIVATE\",\"artifactLocator\":\"https://untrusted.invalid/private\"}");
        assertThat(processor.processNext().block().status()).isEqualTo(COMPLETED);
        verify(completion).failRemaining(lease,"TEST_SOURCE_INPUT_UNAVAILABLE");
        verifyNoInteractions(operational,artifacts,evaluator,probe);
    }

    @Test void changedFrozenInputSelectionFailsBeforePrivateArtifacts() {
        when(jobs.loadInputs(PROJECT,RUN)).thenReturn(Flux.empty());
        processor.processNext().block();
        verify(completion).failRemaining(lease,"TEST_OPERATIONAL_SELECTION_CHANGED"); verifyNoInteractions(artifacts,evaluator);
    }

    @Test void currentDependencyDriftNeverFallsBackToAnotherVersionOrCallsModel() {
        doAnswer(call -> Mono.just(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v2", call.getArgument(0),
                "fixture-manifest-v2", "fixture-family", "fixture-size",
                "fixture-quantization", 32768, Set.of("completion")
            )
        )).when(fixture.runtimeCapabilities).inspect(anyString());
        processor.processNext().block();
        verify(completion).failRemaining(lease,"TEST_MODEL_INCOMPATIBLE"); verifyNoInteractions(artifacts,evaluator);
        verify(fixture.catalog).findVersion(CODE,VERSION);
    }

    @Test void restartKeepsOriginalRuntimeDeadlineApprovalAndExecutionIdentity() {
        var original=PushEvaluatorTestRuntimeSnapshot.freeze(state.get().job(),fixture.contracts,NOW.minusSeconds(60),NOW.plusSeconds(120));
        transition(Status.RUNNING,ItemStatus.RUNNING,null);
        when(operational.find(PROJECT,RUN)).thenReturn(Mono.just(original));
        processor.processNext().block();
        var command=ArgumentCaptor.forClass(EvaluationCommand.class); verify(evaluator).evaluate(command.capture(),any(),any(),eq(ADVISORY));
        assertThat(command.getValue().retentionDeadline()).isEqualTo(original.retentionDeadline());
        assertThat(command.getValue().approvalId()).isEqualTo(original.approvalId());
        assertThat(command.getValue().item().itemRef()).isEqualTo(EXECUTION_ITEM.toString());
    }

    @Test void expiredPrivateRetentionIsNeverExtendedOrRestaged() {
        when(operational.find(PROJECT,RUN)).thenReturn(Mono.just(PushEvaluatorTestRuntimeSnapshot.freeze(state.get().job(),fixture.contracts,NOW.minusSeconds(120),NOW.minusSeconds(1))));
        processor.processNext().block();
        verify(completion).failRemaining(lease,"TEST_SOURCE_RETENTION_EXPIRED"); verifyNoInteractions(artifacts,evaluator,probe);
    }

    @Test void failedArtifactPromotionCannotReachExecutor() {
        when(artifacts.readNormalizedRow(PROJECT,RUN,EXECUTION_ITEM)).thenReturn(Mono.empty());
        processor.processNext().block();
        verify(completion).failRemaining(lease,"TEST_PRIVATE_INPUT_PROMOTION_INCOMPLETE"); verifyNoInteractions(evaluator);
    }

    @Test void alreadyPromotedIdenticalPrivateArtifactIsAnIdempotentRecovery() {
        when(artifacts.promoteStagedNormalizedRows(PROJECT,RUN,lease.token(),List.of(EXECUTION_ITEM))).thenReturn(Mono.just(Set.of()));
        assertThat(processor.processNext().block().status()).isEqualTo(COMPLETED);
        verify(evaluator).evaluate(any(),any(),any(),eq(ADVISORY));
        verify(completion,never()).failRemaining(any(),anyString());
    }

    @Test void failedBootstrapCleansOnlyThisLeaseStagingWithoutDeletingCanonicalInputs() {
        doReturn(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"TEST_BOOTSTRAP_FAILED"))).when(operational).bootstrap(any());
        processor.processNext().block();
        verify(artifacts).deleteStagedNormalizedRows(PROJECT,RUN,lease.token(),List.of(EXECUTION_ITEM));
        verify(artifacts,never()).deleteNormalizedRows(any(),any(),any());
        verify(artifacts,never()).promoteStagedNormalizedRows(any(),any(),any(),any());
        verifyNoInteractions(evaluator); verify(completion).failRemaining(lease,"TEST_BOOTSTRAP_FAILED");
    }

    @Test void lostLeaseCannotCommitFailureOrBootstrapApproval() {
        when(work.requireOwned(lease)).thenReturn(Mono.just(state.get()),Mono.error(new FencedLeaseRunner.LeaseLostException()));
        var result=processor.processNext().block();
        assertThat(result.status()).isEqualTo(FAILED); assertThat(result.failure()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
        verifyNoInteractions(artifacts,evaluator,completion); verify(work).release(lease);
    }

    @Test void unexpectedExecutorFailureRemainsRecoverableInsteadOfInventingTerminalUsage() {
        when(evaluator.evaluate(any(),any(),any(),eq(ADVISORY))).thenReturn(Mono.error(new IllegalStateException("PRIVATE_RUNTIME_SENTINEL")));
        assertThat(processor.processNext().block().status()).isEqualTo(FAILED);
        assertThat(state.get().items().getFirst().status()).isEqualTo(ItemStatus.RUNNING);
        verifyNoInteractions(completion); verify(work).release(lease);
    }

    private void transition(Status status,ItemStatus itemStatus,String code) {
        var previous=state.get(); var job=previous.job(); var item=previous.items().getFirst();
        state.set(new Snapshot(new Job(job.id(),job.projectId(),job.datasetId(),job.datasetRevisionId(),job.material(),job.dependencies(),job.requestFingerprint(),
            job.datasetPurpose(),job.selectionMode(),job.parentRunId(),job.attempt(),job.itemCount(),status,job.revision()+1,job.createdBy(),job.createdAt(),NOW,
            status==Status.RUNNING?null:NOW),List.of(new SelectedItem(item.executionItemId(),item.itemId(),item.executionOrdinal(),item.frozenOrdinal(),item.frozenItemRevision(),
                itemStatus,item.stateRevision()+1,code,NOW,itemStatus==ItemStatus.RUNNING?null:NOW))));
    }
}
