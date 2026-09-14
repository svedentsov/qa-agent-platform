package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;

/** The platform owns the complete control workflow; model HTTP is always outside a transaction. */
@Service
public final class PushGoldenNativeControlService {
    public enum Disposition { PROGRESSED, WAITING, COMPLETED, FAILED }
    public record IndependentSuccessorRequest(UUID projectId,UUID parentRunId,UUID parentControlId,UUID actorUserId,
        UUID evaluatorVersionId,UUID profilePublicationId,String publishedFingerprint,String idempotencyKey) { }
    private final PushGoldenNativeControlPort controls;
    private final PushGoldenNativeControlPlanner planner;
    private final PushGoldenInferencePort journal;
    private final PushGoldenInferenceService inference;
    private final PushGoldenInferenceProtocol protocol;
    private final PushDatasetPort datasets;
    private final PushDatasetTestRunPort runs;
    private final PushDatasetTestRunService launches;
    private final PushGoldenDatasetCorpusService corpus;
    private final PushGoldenControlIsolationPort isolation;
    private final PushGoldenControlIsolationService audits;
    private final PushGoldenDatasetReleasePort releases;
    private final PushGoldenNativePublicationPort publications;
    private final Clock clock;

    public PushGoldenNativeControlService(PushGoldenNativeControlPort controls,PushGoldenNativeControlPlanner planner,
        PushGoldenInferencePort journal,PushGoldenInferenceService inference,PushGoldenInferenceProtocol protocol,
        PushDatasetPort datasets,PushDatasetTestRunPort runs,PushDatasetTestRunService launches,
        PushGoldenDatasetCorpusService corpus,PushGoldenControlIsolationPort isolation,PushGoldenControlIsolationService audits,
        PushGoldenDatasetReleasePort releases,PushGoldenNativePublicationPort publications,Clock clock) {
        this.controls=controls; this.planner=planner; this.journal=journal; this.inference=inference; this.protocol=protocol;
        this.datasets=datasets; this.runs=runs; this.launches=launches; this.corpus=corpus; this.isolation=isolation;
        this.audits=audits; this.releases=releases; this.publications=java.util.Objects.requireNonNull(publications);
        this.clock=java.util.Objects.requireNonNull(clock);
    }
    /**
     * Explicitly starts a new independent control after a new published
     * evaluator/profile fingerprint. This command is separate from worker
     * recovery and never invokes recovery, inference, or model transport.
     */
    public Mono<IndependentSuccessor> createIndependentSuccessor(IndependentSuccessorRequest request) {
        if (request==null || request.projectId()==null || request.parentRunId()==null || request.parentControlId()==null
            || request.actorUserId()==null || request.evaluatorVersionId()==null || request.profilePublicationId()==null
            || !hexFingerprint(request.publishedFingerprint()) || !idempotencyKey(request.idempotencyKey()))
            return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST,
                "GOLDEN_NATIVE_CONTROL_SUCCESSOR_INVALID"));
        String publishedFingerprint=request.publishedFingerprint().toLowerCase(java.util.Locale.ROOT);
        String idempotencyKey=request.idempotencyKey().trim();
        UUID successorId=PushStableIds.forFact(request.parentControlId(),"native-independent-control-successor",publishedFingerprint);
        UUID successorRunId=PushStableIds.forFact(successorId,"golden-pipeline-run","v1");
        UUID controlId=PushStableIds.forFact(successorId,"native-control","v1");
        UUID controlDatasetId=PushStableIds.forFact(successorId,"held-out-dataset","v1");
        String requestFingerprint=hash("golden-independent-control-successor-v1:"+request.projectId()+":"
            +request.parentRunId()+":"+request.parentControlId()+":"+request.evaluatorVersionId()+":"
            +request.profilePublicationId()+":"+publishedFingerprint);
        return controls.createIndependentSuccessor(new IndependentSuccessorCommand(request.projectId(),request.parentRunId(),
            request.parentControlId(),request.actorUserId(),request.evaluatorVersionId(),request.profilePublicationId(),
            publishedFingerprint,successorId,successorRunId,controlId,controlDatasetId,requestFingerprint,
            hash(idempotencyKey)));
    }
    /** Empty means the selected work still belongs to annotation/readiness, not control. */
    public Mono<Disposition> drain(Work work) {
        return releases.findContext(work.lease().projectId(),work.goldenDatasetId()).filter(context->context.candidateId()!=null)
            .flatMap(context->advance(work).expand(result->result==Disposition.PROGRESSED ? advance(work):Mono.empty(),1).last());
    }
    public Mono<Disposition> advance(Work work) {
        return controls.inTransaction(work,()->controls.scope(work).flatMap(scope->initialize(work,scope)
            .map(control->new Current(scope,control)))).flatMap(current -> {
                var scope=current.scope(); var control=current.control();
                return switch(control.state()) {
                    case "GENERATING" -> generate(work,scope,control);
                    case "ISOLATING" -> launch(work,scope,control);
                    case "RUNNING" -> observe(work,scope,control);
                    case "COMPLETED" -> controls.inTransaction(work,()->controls.project(work))
                        .thenReturn(Disposition.COMPLETED);
                    case "FAILED" -> controls.inTransaction(work,()->controls.project(work))
                        .thenReturn(Disposition.FAILED);
                    default -> Mono.error(failure("GOLDEN_NATIVE_CONTROL_STATE_INVALID"));
                };
            });
    }
    private record Current(Scope scope,Control control) { }
    private Mono<Control> initialize(Work work,Scope scope) {
        return controls.find(work).switchIfEmpty(Mono.defer(()->releases.findContext(scope.projectId(),scope.goldenDatasetId())
            .filter(context->"READY_TO_PUBLISH".equals(context.status()) && context.candidateId()!=null)
            .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_MATERIALIZATION_REQUIRED"))).flatMap(context -> {
                UUID id=PushStableIds.forFact(context.candidateId(),"native-independent-control",work.lease().runId().toString());
                UUID datasetId=PushStableIds.forFact(id,"dataset","v1");
                return controls.recovery(work,context.candidateId()).flatMap(previous -> {
                    if (!previous.proven()) return Mono.error(failure("GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN"));
                    return controls.recover(work,id,context.candidateId(),previous)
                        .flatMap(control->controls.members(control.id()).collectList()
                            .flatMap(members->retained(scope,control,members)).thenReturn(control));
                }).switchIfEmpty(Mono.defer(()->datasets.createDataset(new PushDatasetPort.CreateDatasetCommand(datasetId,scope.projectId(),
                    "Независимый контроль · "+scope.evaluatorCode(),"Контрольный набор для закреплённой версии проверки; подготовлен платформой.",
                    DatasetPurpose.HELD_OUT,scope.actor().toString(),clock.instant()))
                    .flatMap(dataset->controls.initialize(work,id,dataset.id(),context.candidateId()))))
                    .flatMap(control->controls.project(work).thenReturn(control));
            })));
    }
    private Mono<Disposition> generate(Work work,Scope scope,Control control) {
        // A persisted response or in-flight operation always precedes any new generation.
        return controls.pending(control.id()).flatMap(packet->resume(work,scope,control,packet))
            .switchIfEmpty(Mono.defer(()->controls.members(control.id()).collectList().flatMap(members -> {
                if (members.size()!=control.required()) return Mono.error(failure("GOLDEN_NATIVE_CONTROL_MEMBERS_INCOMPLETE"));
                if (members.stream().allMatch(member->member.itemId()!=null)) return seal(work,scope,control);
                if (members.stream().anyMatch(member->member.itemId()==null && (member.attempts()>=scope.maximumAttempts()
                    || member.responseAttempts()>=scope.maximumAttempts())))
                    return fail(work,control,"GOLDEN_CONTROL_GENERATION_ATTEMPTS_EXHAUSTED");
                return controls.inTransaction(work,()->controls.pending(control.id())
                    .switchIfEmpty(Mono.defer(()->controls.members(control.id()).filter(member->member.itemId()==null)
                        .take(scope.packetSize()).collectList().flatMap(selected->planner.prepare(work.lease(),scope,control,selected)
                            .flatMap(request->journal.prepare(work.lease(),request).then(controls.reserve(control.id(),
                                PushStableIds.forFact(control.id(),"control-packet",request.binding().packetKey()),request.operationId(),
                                selected.stream().map(Member::ordinal).toList())))))))
                    .flatMap(packet->resume(work,scope,control,packet));
            })));
    }
    private Mono<Disposition> resume(Work work,Scope scope,Control control,Packet packet) {
        return Mono.zip(journal.find(scope.projectId(),packet.operationId()).switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_OPERATION_NOT_FOUND"))),
            controls.members(control.id()).filter(member->packet.ordinals().contains(member.ordinal()))
                .map(Member::responseAttempts).reduce(0,Math::max)).flatMap(parts -> {
                var operation=parts.getT1(); int previousAttempts=parts.getT2();
                if (operation.state()==State.UNKNOWN) return fail(work,control,"GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
                if (operation.state()==State.REJECTED) {
                    if (packet.attempt()+previousAttempts>=scope.maximumAttempts()) return fail(work,control,"GOLDEN_CONTROL_RESPONSE_ATTEMPTS_EXHAUSTED");
                    return controls.inTransaction(work,()->journal.request(scope.projectId(),packet.operationId()).flatMap(previous -> {
                        var b=previous.binding();
                        var body=PushGoldenInferenceProtocol.parse(previous.body());
                        var retry=protocol.prepare(new Binding(b.projectId(),b.programId(),b.goldenDatasetId(),b.evaluatorCode(),b.evaluatorVersionId(),
                            b.stage(),b.role(),b.packetKey(),b.attempt()+1,b.principalGrantId(),b.authorityManifestHash(),b.referencesHash()),
                            previous.settings(),body.path("messages").path(1).path("content").asText(),body.path("format"));
                        if (!java.util.Arrays.equals(retry.body(),previous.body())) return Mono.error(failure("GOLDEN_NATIVE_CONTROL_RETRY_DRIFT"));
                        return journal.prepare(work.lease(),retry).then(controls.retry(packet,retry.operationId()));
                    })).thenReturn(Disposition.PROGRESSED);
                }
                return inference.dispatch(work.lease(),operation.id()).flatMap(result -> switch(result.state()) {
                    case SUCCEEDED -> apply(work,scope,control,packet);
                    case UNKNOWN -> fail(work,control,"GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
                    case REJECTED -> Mono.just(Disposition.PROGRESSED);
                    default -> Mono.just(Disposition.WAITING);
                });
            });
    }
    private record Generated(Member member,NormalizedContent content,String rationale) { }
    private record Application(List<Member> members,List<Generated> generated,List<Rejected> rejected,List<NormalizedContent> retained) { }
    private Mono<Disposition> apply(Work work,Scope scope,Control control,Packet packet) {
        return readApplication(work,scope,control,packet).flatMap(application -> {
            // Reference scans and fingerprints can take minutes on a real project.
            // They must not hold the run row needed by the independent heartbeat.
            // Final sealed isolation still revalidates the complete project scope before launch.
            Mono<List<PushGoldenDatasetCorpusService.ControlScreening>> screened=application.generated().isEmpty() ? Mono.just(List.of())
                :corpus.screenIndependentControlCandidates(scope.projectId(),scope.goldenDatasetId(),control.datasetId(),revisionId(control),
                    application.retained(),application.generated().stream().map(Generated::content).toList(),clock.instant());
            return screened.flatMap(results->commitApplication(work,scope,control,packet,application,results));
        }).thenReturn(Disposition.PROGRESSED);
    }
    private Mono<Application> readApplication(Work work,Scope scope,Control control,Packet packet) {
        return controls.inTransaction(work,()->controls.pending(control.id())
            .filter(current->current.id().equals(packet.id()) && current.operationId().equals(packet.operationId()))
                .flatMap(current->Mono.zip(journal.response(scope.projectId(),packet.operationId()),controls.members(control.id()).collectList())
                    .flatMap(parts -> {
                        Response response=parts.getT1();
                        if (response.outcome()!=State.SUCCEEDED || response.body()==null
                            || !PushGoldenInferenceProtocol.sha256(response.body()).equals(response.bodySha256()))
                            return Mono.error(failure("GOLDEN_NATIVE_CONTROL_RESPONSE_HASH_MISMATCH"));
                        var envelope=PushGoldenInferenceProtocol.parse(response.body());
                        var values=PushGoldenInferenceProtocol.parse(envelope.path("message").path("content").asText().getBytes(StandardCharsets.UTF_8)).path("rows");
                        var members=parts.getT2();
                        var selected=members.stream().filter(member->packet.ordinals().contains(member.ordinal())).toList();
                        var byCase=new LinkedHashMap<String,JsonNode>();
                        boolean valid=values.isArray() && values.size()==selected.size() && selected.size()==packet.ordinals().size();
                        for (JsonNode value:values) if (byCase.putIfAbsent(value.path("caseId").asText(),value)!=null) valid=false;
                        if (!byCase.keySet().equals(selected.stream().map(Member::caseId).collect(java.util.stream.Collectors.toSet()))) valid=false;
                        if (!valid) return Mono.just(new Application(members,List.of(),selected.stream()
                            .map(member->new Rejected(member.ordinal(),"GOLDEN_CONTROL_MEMBERSHIP_INVALID")).toList(),List.of()));
                        var generated=new ArrayList<Generated>();
                        for (Member member:selected) {
                            JsonNode value=byCase.get(member.caseId());
                            if (member.itemId()!=null || !member.label().equals(value.path("label").asText()))
                                return Mono.error(failure("GOLDEN_NATIVE_CONTROL_ORACLE_IDENTITY_DRIFT"));
                            generated.add(new Generated(member,new NormalizedContent(value.path("title").asText(),value.path("body").asText(),
                                optional(value,"insightTitle"),optional(value,"insightDescription")),value.path("rationale").asText()));
                        }
                        return retained(scope,control,members).map(accepted->new Application(members,List.copyOf(generated),List.of(),accepted));
                    })));
    }
    private Mono<Void> commitApplication(Work work,Scope scope,Control control,Packet packet,Application application,
        List<PushGoldenDatasetCorpusService.ControlScreening> screened) {
        return controls.inTransaction(work,()->isolation.inProjectIsolationTransaction(scope.projectId(),()->
            controls.pending(control.id()).filter(current->current.id().equals(packet.id()) && current.operationId().equals(packet.operationId()))
                .flatMap(current->controls.members(control.id()).collectList().flatMap(members -> {
                    if (!members.equals(application.members())) return Mono.error(failure("GOLDEN_NATIVE_CONTROL_MEMBERS_CHANGED"));
                    var accepted=new ArrayList<Accepted>(); var rejected=new ArrayList<>(application.rejected());
                    return retained(scope,control,members).thenMany(Flux.fromIterable(screened).concatMap(screen -> {
                        Generated row=application.generated().get(screen.index());
                        if (screen.failureCode()!=null) { rejected.add(new Rejected(row.member().ordinal(),screen.failureCode())); return Mono.empty(); }
                        UUID itemId=PushStableIds.forFact(control.id(),"control-item",Integer.toString(row.member().ordinal()));
                        var input=new PushInput(row.content().title(),row.content().description(),"ru-RU","ALL","UNSPECIFIED",
                            null,row.content().insightTitle(),row.content().insightDescription(),null,null,null,null);
                        var expected=Decision.valueOf(row.member().label());
                        var oracle=new Oracle(expected,Map.of(scope.evaluatorCode(),new EvaluatorExpectation(expected,null,null,List.of())));
                        return datasets.createItem(new PushDatasetPort.CreateItemCommand(itemId,scope.projectId(),control.datasetId(),
                            "Контрольный пример "+row.member().ordinal(),input,oracle,LabelStatus.REVIEWED,scope.actor().toString(),clock.instant()))
                            .doOnNext(item->accepted.add(new Accepted(row.member().ordinal(),item.id(),
                                PushContentFingerprints.normalizedContentHash(row.content()),row.rationale())));
                    })).then(Mono.defer(()->controls.apply(control.id(),packet,accepted,rejected)));
                })).then(controls.project(work))));
    }
    private Mono<List<NormalizedContent>> retained(Scope scope,Control control,List<Member> members) {
        return datasets.listItems(scope.projectId(),control.datasetId()).collectList().map(items -> {
            var expected=members.stream().filter(member->member.itemId()!=null).toList();
            if (items.size()!=expected.size()) throw failure("GOLDEN_NATIVE_CONTROL_WORKING_VALUES_CHANGED");
            var indexed=items.stream().collect(java.util.stream.Collectors.toMap(DatasetItem::id,item->item));
            var result=new ArrayList<NormalizedContent>();
            for (Member member:expected) {
                DatasetItem item=indexed.get(member.itemId());
                if (item==null || item.lifecycle()!=ItemLifecycle.ACTIVE || item.labelStatus()!=LabelStatus.REVIEWED || item.oracle()==null
                    || !member.label().equals(item.oracle().overallVerdict().name()) || item.oracle().evaluatorExpectations().size()!=1
                    || item.oracle().evaluatorExpectations().get(scope.evaluatorCode())==null
                    || !member.label().equals(item.oracle().evaluatorExpectations().get(scope.evaluatorCode()).decision().name()))
                    throw failure("GOLDEN_NATIVE_CONTROL_WORKING_VALUES_CHANGED");
                var input=new NormalizedContent(item.input().title(),item.input().body(),item.input().insightTitle(),item.input().insightDescription());
                if (!member.inputHash().equals(PushContentFingerprints.normalizedContentHash(input)))
                    throw failure("GOLDEN_NATIVE_CONTROL_WORKING_VALUES_CHANGED");
                var expectation=item.oracle().evaluatorExpectations().get(scope.evaluatorCode());
                if (expectation.minimumScore()!=null || expectation.maximumScore()!=null || !expectation.findingCodes().isEmpty())
                    throw failure("GOLDEN_NATIVE_CONTROL_WORKING_VALUES_CHANGED");
                result.add(input);
            }
            return List.copyOf(result);
        });
    }
    private Mono<Disposition> seal(Work work,Scope scope,Control control) {
        return controls.inTransaction(work,()->controls.find(work).filter(current->"GENERATING".equals(current.state()))
            .flatMap(current->controls.members(control.id()).collectList().flatMap(members->retained(scope,control,members))
            .then(controls.executionRecovery(control.id()).map(ExecutionRecovery::revisionId)
                .switchIfEmpty(Mono.defer(()->datasets.findDataset(scope.projectId(),control.datasetId())
                    .flatMap(dataset->launches.createRevisionForGoldenWorker(scope.projectId(),control.datasetId(),revisionId(control),dataset.revision(),scope.actor()))
                    .map(DatasetRevision::id))))
            .flatMap(revision->controls.attachRevision(control.id(),revision))).then(controls.project(work)))
            .thenReturn(Disposition.PROGRESSED);
    }
    private Mono<Disposition> launch(Work work,Scope scope,Control control) {
        return controls.inTransaction(work,()->isolation.inProjectIsolationTransaction(scope.projectId(),()->
            audits.attestAuthorized(scope.projectId(),scope.goldenDatasetId(),control.candidateId(),control.datasetId(),control.revisionId(),
                hash("native-control-isolation:"+control.id()),scope.actor().toString())))
            // Operational provisioning owns its own durable fence. Never keep the pipeline transaction open across it.
            .then(controls.executionRecovery(control.id())
                .flatMap(recovery->launches.recoverIndependentControlForGoldenWorker(scope.projectId(),control.id(),scope.actor()))
                .switchIfEmpty(Mono.defer(()->launches.launchIndependentControlForGoldenWorker(scope.projectId(),control.datasetId(),"native-control-launch:"+control.id(),
                    new ExactSingleEvaluatorLaunchRequest(control.revisionId(),scope.publicationId(),
                        new EvaluatorVersionSelection(scope.evaluatorCode(),scope.evaluatorVersionId())),scope.actor()))))
            .flatMap(run->controls.inTransaction(work,()->controls.attachRun(control.id(),run.id()).then(controls.project(work))))
            .thenReturn(Disposition.PROGRESSED)
            .onErrorResume(PushQualityFailure.class,error -> Set.of("GOLDEN_CONTROL_INPUT_NEAR_OVERLAP","GOLDEN_DATASET_IMPORT_EXACT_OVERLAP",
                "GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP","GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP","GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP").contains(error.code())
                ? fail(work,control,error.code()):Mono.error(error));
    }
    private Mono<Disposition> observe(Work work,Scope scope,Control control) {
        return runs.findRun(scope.projectId(),control.testRunId()).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_CONTROL_RUN_MISSING")))
            .flatMap(run -> {
                if (run.status()==RunStatus.FAILED) return fail(work,control,"GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED");
                if (run.status()!=RunStatus.COMPLETED)
                    return run.status()==RunStatus.PARTIAL
                        ? fail(work,control,"GOLDEN_NATIVE_CONTROL_RUN_INCOMPLETE")
                        : controls.inTransaction(work,()->controls.project(work)).thenReturn(Disposition.WAITING);
                String completionFailure=completionFailure(run,scope,control);
                if (completionFailure!=null)
                    return fail(work,control,completionFailure);
                return controls.inTransaction(work,()->publications.admit(work,control).flatMap(publication -> {
                    if ("RELEASED".equals(publication.state())) {
                        return controls.terminal(control.id(),null).then(controls.project(work))
                            .thenReturn(Disposition.COMPLETED);
                    }
                    if (Set.of("CONTROL_FAILED","FAILED").contains(publication.state())) {
                        String code=publication.failureCode()==null ? "GOLDEN_INDEPENDENT_CONTROL_FAILED":publication.failureCode();
                        return controls.terminal(control.id(),code).then(controls.project(work)).thenReturn(Disposition.FAILED);
                    }
                    // The single successor worker observes this exact already-completed run.
                    // No second launch or old decision/manifest publisher is invoked here.
                    return controls.project(work).thenReturn(Disposition.WAITING);
                }));
            });
    }
    private static String completionFailure(TestRun run,Scope scope,Control control) {
        if (!scope.projectId().equals(run.projectId())
            || !control.datasetId().equals(run.datasetId())
            || !control.revisionId().equals(run.datasetRevisionId())
            || !scope.publicationId().equals(run.profilePublicationId())
            || run.purpose()!=DatasetPurpose.HELD_OUT
            || run.itemCount()!=control.required()
            || run.completedItemCount()!=run.itemCount()
            || run.failedItemCount()!=0
            || run.failureCode()!=null
            || run.evaluatorVersions().size()!=1
            || !scope.evaluatorCode().equals(run.evaluatorVersions().getFirst().evaluatorCode())
            || !scope.evaluatorVersionId().equals(run.evaluatorVersions().getFirst().evaluatorVersionId())) {
            return "GOLDEN_NATIVE_CONTROL_SCOPE_MISMATCH";
        }
        var metrics=run.metrics();
        var evaluator=metrics==null ? null:metrics.evaluators().get(scope.evaluatorCode());
        if (metrics==null || metrics.completedItems()!=run.itemCount()
            || metrics.failedItems()!=0 || metrics.evaluators().size()!=1
            || evaluator==null || evaluator.evaluated()!=run.itemCount()) {
            return "GOLDEN_NATIVE_CONTROL_RESULT_INCOMPLETE";
        }
        return null;
    }
    private Mono<Disposition> fail(Work work,Control control,String code) {
        return controls.inTransaction(work,()->controls.terminal(control.id(),code).then(controls.project(work))).thenReturn(Disposition.FAILED);
    }
    private static UUID revisionId(Control control) { return PushStableIds.forFact(control.id(),"control-revision","v1"); }
    private static String optional(JsonNode value,String field) { return value.hasNonNull(field) ? value.path(field).asText():null; }
    private static String hash(String value) { return PushEvaluatorQualityPolicyService.sha256Text(value); }
    private static boolean hexFingerprint(String value) { return value!=null && value.matches("[0-9a-fA-F]{64}"); }
    private static boolean idempotencyKey(String value) {
        return value!=null && !value.isBlank() && value.trim().length()>=16 && value.trim().length()<=128;
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code); }
}
