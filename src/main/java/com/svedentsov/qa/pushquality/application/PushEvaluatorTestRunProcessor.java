package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputMaterializer.MaterializedInput;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestOperationalPort.Bootstrap;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestOperationalPort.Input;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestWorkPort.Lease;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Clock;
import java.time.Duration;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN;
import static com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.WorkerKind.EVALUATOR_TEST;
import static com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy.BYPASS;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority.ADVISORY;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Input-only standalone execution through the common evaluator/attempt/budget runtime. */
@Service
public final class PushEvaluatorTestRunProcessor {
    static final Duration LEASE_DURATION=Duration.ofMinutes(5);
    private static final Duration PRIVATE_RETENTION=Duration.ofDays(7);
    private final String owner="evaluator-test-"+UUID.randomUUID();
    private final PushEvaluatorTestWorkPort work;
    private final PushEvaluatorTestRunPort jobs;
    private final PushEvaluatorTestOperationalPort operational;
    private final PushEvaluatorTestCompletionPort completion;
    private final PushEvaluatorTestCancellationPort cancellation;
    private final PushEvaluatorInputMaterializer inputs;
    private final PushArtifactStorePort artifacts;
    private final PushRecipientHasher recipients;
    private final PushGlobalEvaluatorPort globals;
    private final PushEvaluatorTestDependencyResolver dependencies;
    private final PushEvaluatorProjectReferenceResolver references;
    private final PushConfigurableEvaluatorSelector selector;
    private final PushConfigurableEvaluatorExecutionService evaluator;
    private final PushSemanticTaskContractRegistry contracts;
    private final FencedLeaseRunner leases;
    private final Clock clock;

    @Autowired
    public PushEvaluatorTestRunProcessor(PushEvaluatorTestWorkPort work,PushEvaluatorTestRunPort jobs,
        PushEvaluatorTestOperationalPort operational,PushEvaluatorTestCompletionPort completion,PushEvaluatorTestCancellationPort cancellation,PushEvaluatorInputMaterializer inputs,
        PushArtifactStorePort artifacts,PushRecipientHasher recipients,PushGlobalEvaluatorPort globals,
        PushEvaluatorTestDependencyResolver dependencies,PushEvaluatorProjectReferenceResolver references,
        PushConfigurableEvaluatorSelector selector,PushConfigurableEvaluatorExecutionService evaluator,
        PushSemanticTaskContractRegistry contracts,PushWorkerLeaseMetricsPort metrics) {
        this(work,jobs,operational,completion,cancellation,inputs,artifacts,recipients,globals,dependencies,references,selector,evaluator,contracts,metrics,Clock.systemUTC());
    }

    PushEvaluatorTestRunProcessor(PushEvaluatorTestWorkPort work,PushEvaluatorTestRunPort jobs,
        PushEvaluatorTestOperationalPort operational,PushEvaluatorTestCompletionPort completion,PushEvaluatorTestCancellationPort cancellation,PushEvaluatorInputMaterializer inputs,
        PushArtifactStorePort artifacts,PushRecipientHasher recipients,PushGlobalEvaluatorPort globals,
        PushEvaluatorTestDependencyResolver dependencies,PushEvaluatorProjectReferenceResolver references,
        PushConfigurableEvaluatorSelector selector,PushConfigurableEvaluatorExecutionService evaluator,
        PushSemanticTaskContractRegistry contracts,PushWorkerLeaseMetricsPort metrics,Clock clock) {
        this.work=Objects.requireNonNull(work); this.jobs=Objects.requireNonNull(jobs); this.operational=Objects.requireNonNull(operational);
        this.completion=Objects.requireNonNull(completion); this.cancellation=Objects.requireNonNull(cancellation);
        this.inputs=Objects.requireNonNull(inputs); this.artifacts=Objects.requireNonNull(artifacts);
        this.recipients=Objects.requireNonNull(recipients); this.globals=Objects.requireNonNull(globals); this.dependencies=Objects.requireNonNull(dependencies);
        this.references=Objects.requireNonNull(references); this.selector=Objects.requireNonNull(selector); this.evaluator=Objects.requireNonNull(evaluator);
        this.contracts=Objects.requireNonNull(contracts); this.leases=new FencedLeaseRunner(Objects.requireNonNull(metrics)); this.clock=Objects.requireNonNull(clock);
    }

    /** Internal worker entry point, never a project authorization API. No claim means an empty Mono. */
    public Mono<FenceOutcome<Snapshot>> processNext() {
        return Mono.usingWhen(work.claimNext(owner,LEASE_DURATION),
            lease->leases.run(EVALUATOR_TEST,LEASE_DURATION,()->work.renew(lease,LEASE_DURATION),()->process(lease)),
            work::release,(lease,ignored)->work.release(lease),work::release);
    }

    private Mono<Snapshot> process(Lease lease) {
        return work.requireOwned(lease).flatMap(snapshot->{
            if (cancelled(snapshot.job().status())) return cancellation.reconcile(lease);
            if (terminal(snapshot.job().status())) return completion.reconcile(lease);
            return prepare(snapshot).flatMap(prepared->runtime(lease,snapshot,prepared)
                .flatMap(runtime->next(lease,runtime,prepared,
                    PushSemanticPlanningBudget.forProfileRun(runtime.startedAt(),snapshot.job().itemCount(),1),20)));
        }).onErrorResume(PushQualityFailure.class,error->work.requireOwned(lease).flatMap(current->
            cancelled(current.job().status())?cancellation.reconcile(lease):completion.failRemaining(lease,error.code())));
    }

    private Mono<List<Prepared>> prepare(Snapshot snapshot) {
        return jobs.loadInputs(snapshot.job().projectId(),snapshot.job().id()).take(21).collectList()
            .flatMap(selected->Mono.fromCallable(()->{
                if (selected.size()!=snapshot.job().itemCount() || !selected.stream().map(SelectedInput::selection).toList().equals(snapshot.items())) {
                    throw failure("TEST_OPERATIONAL_SELECTION_CHANGED");
                }
                var result=new ArrayList<Prepared>(); var duplicates=new HashSet<String>();
                for (var source:selected) {
                    var item=source.selection(); var job=snapshot.job();
                    var material=inputs.prepare(new InputSnapshot(job.projectId(),job.datasetId(),job.datasetRevisionId(),item.itemId(),
                        item.frozenOrdinal(),item.frozenItemRevision(),source.inputJson()));
                    if (material.preview().state()!=PushEvaluatorMappingSourceReader.State.READY) throw failure("TEST_SOURCE_INPUT_UNAVAILABLE");
                    if (!duplicates.add(material.preview().duplicateKey())) throw failure("TEST_DUPLICATE_CANDIDATE");
                    var content=material.preview().content();
                    result.add(new Prepared(item.executionItemId(),material,new SemanticContentItem(item.executionItemId().toString(),content.contentHash(),
                        content.title(),content.description(),content.deterministicSignals(),content.referenceEvidence(),content.campaignContext(),content.insightTitle(),content.insightDescription())));
                }
                return List.copyOf(result);
            }).subscribeOn(Schedulers.boundedElastic()));
    }

    private Mono<PushEvaluatorTestRuntimeSnapshot> runtime(Lease lease,Snapshot snapshot,List<Prepared> prepared) {
        return operational.find(lease.projectId(),lease.runId()).switchIfEmpty(Mono.defer(()->{
            if (snapshot.job().status()==Status.CANCEL_REQUESTED) return Mono.error(failure("TEST_EXECUTION_CANCELLED"));
            var started=lease.claimedAt().isBefore(snapshot.job().updatedAt())?snapshot.job().updatedAt():lease.claimedAt();
            return Mono.just(PushEvaluatorTestRuntimeSnapshot.freeze(snapshot.job(),contracts,started,started.plus(PRIVATE_RETENTION)));
        })).flatMap(runtime->{
            runtime.requireJob(snapshot.job());
            if (!clock.instant().isBefore(runtime.retentionDeadline())) return Mono.error(failure("TEST_SOURCE_RETENTION_EXPIRED"));
            return requireDependencies(runtime).then(work.requireOwned(lease)).flatMap(current->{
                if (terminal(current.job().status())) return Mono.error(failure("TEST_EXECUTION_CANCELLED"));
                if (current.job().status()==Status.CANCEL_REQUESTED) return Mono.just(runtime);
                return stage(lease,runtime,prepared);
            });
        });
    }

    private Mono<PushEvaluatorTestRuntimeSnapshot> stage(Lease lease,PushEvaluatorTestRuntimeSnapshot runtime,List<Prepared> prepared) {
        var ids=prepared.stream().map(Prepared::executionItemId).toList();
        return Mono.usingWhen(Mono.just(ids),ownedIds->Flux.fromIterable(prepared).concatMap(item->artifacts.stageNormalizedRow(lease.projectId(),lease.runId(),lease.token(),
            item.executionItemId(),item.input().normalized()).map(stored->new Input(item.executionItemId(),item.content().contentHash(),
                recipients.hash(lease.projectId(),item.input().recipientId()),stored.locator()))).collectList()
            .flatMap(staged->work.requireOwned(lease).then(Mono.defer(()->operational.bootstrap(new Bootstrap(runtime,staged)))))
            .flatMap(stored->work.requireOwned(lease).then(artifacts.promoteStagedNormalizedRows(lease.projectId(),lease.runId(),lease.token(),ids))
                // The shared store returns only newly promoted IDs. Existing
                // identical artifacts are a successful idempotent replay.
                .flatMap(promoted->Set.copyOf(ids).containsAll(promoted)?Flux.fromIterable(prepared).concatMap(item->
                    artifacts.readNormalizedRow(lease.projectId(),lease.runId(),item.executionItemId())
                        .filter(item.input().normalized()::equals).switchIfEmpty(Mono.error(failure("TEST_PRIVATE_INPUT_PROMOTION_INCOMPLETE"))))
                    .then(Mono.just(stored)):Mono.error(failure("TEST_PRIVATE_INPUT_PROMOTION_INCOMPLETE"))))
            .flatMap(stored->work.requireOwned(lease).thenReturn(stored)),
            ownedIds->artifacts.deleteStagedNormalizedRows(lease.projectId(),lease.runId(),lease.token(),ownedIds),
            (ownedIds,ignored)->artifacts.deleteStagedNormalizedRows(lease.projectId(),lease.runId(),lease.token(),ownedIds),
            ownedIds->artifacts.deleteStagedNormalizedRows(lease.projectId(),lease.runId(),lease.token(),ownedIds));
    }

    private Mono<Snapshot> next(Lease lease,PushEvaluatorTestRuntimeSnapshot runtime,List<Prepared> prepared,PushSemanticPlanningBudget budget,int remaining) {
        if (remaining==0) return completion.reconcile(lease);
        return work.requireOwned(lease).flatMap(current->{
            if (cancelled(current.job().status())) return cancellation.reconcile(lease);
            return work.nextItem(lease).flatMap(item->{
            Prepared source=prepared.stream().filter(value->value.executionItemId().equals(item.executionItemId())).findFirst()
                .orElseThrow(()->failure("TEST_OPERATIONAL_SELECTION_CHANGED"));
            return work.requireOwned(lease).then(requireDependencies(runtime))
                .then(references.resolveMaterial(lease.projectId(),runtime.material(),source.content()))
                .switchIfEmpty(Mono.error(failure("TEST_EXACT_REFERENCE_UNAVAILABLE"))).flatMap(resolved->{
                    var resolution=PushEvaluatorInputResolver.resolve(runtime.material().bindings().getFirst().executionConfiguration(),source.content(),resolved,source.input().preview().provenance());
                    if (resolution.invocationState()!=PushEvaluatorInputResolver.InvocationState.CALLABLE
                        && resolution.invocationState()!=PushEvaluatorInputResolver.InvocationState.NOT_APPLICABLE) throw failure("TEST_INPUT_MAPPING_NOT_EXECUTABLE");
                    var selection=selector.selectMaterial(runtime.material(),source.content(),resolved);
                    var command=new EvaluationCommand(lease.projectId(),lease.runId(),PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId()),
                        runtime.approvalId(),runtime.dependencies().fingerprint(),source.content(),Map.of(CONFIGURABLE_EVALUATOR_EXECUTE,runtime.taskVersions()),
                        runtime.retentionDeadline(),BYPASS,BATCH_RUN,lease.runId(),runtime.material().executionPlan(),null,runtime.material(),Map.of());
                    return work.requireOwned(lease).then(Mono.defer(()->evaluator.evaluate(command,selection,budget,ADVISORY)))
                        .flatMap(result->{
                            var envelope=PushEvaluatorResultEnvelopeProjector.projectMaterial(runtime.material(),selection,result).getFirst();
                            boolean failed=envelope.status()==EvaluatorResultStatus.FAILED || envelope.status()==EvaluatorResultStatus.UNAVAILABLE;
                            return completion.complete(lease,item,envelope,failed?envelope.safeSummaryCode():null);
                        });
                }).flatMap(ignored->next(lease,runtime,prepared,budget,remaining-1));
            }).switchIfEmpty(Mono.defer(()->completion.reconcile(lease)));
        });
    }

    private Mono<Void> requireDependencies(PushEvaluatorTestRuntimeSnapshot runtime) {
        var binding=runtime.material().bindings().getFirst();
        return globals.findVersion(binding.evaluatorCode(),binding.evaluatorVersionId())
            .switchIfEmpty(Mono.error(failure("TEST_EXACT_VERSION_UNAVAILABLE")))
            .flatMap(version -> dependencies.verifyFrozen(
                runtime.material(),
                version,
                runtime.dependencies()
            ));
    }
    private static boolean terminal(Status status) { return status==Status.COMPLETED || status==Status.PARTIAL || status==Status.FAILED || status==Status.CANCELLED; }
    private static boolean cancelled(Status status) { return status==Status.CANCEL_REQUESTED || status==Status.CANCELLED; }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(UNPROCESSABLE_ENTITY,code); }
    private record Prepared(UUID executionItemId,MaterializedInput input,SemanticContentItem content) {
        @Override public String toString() { return "DiagnosticPrepared[itemId="+executionItemId+", input=[REDACTED]]"; }
    }
}
