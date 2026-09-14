package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionPort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

/** Authenticated intent becomes one immutable server admission, not a caller-owned process/heartbeat. */
@Service
public final class PushGoldenNativeAdmissionService {
    /** Golden role execution is deliberately independent from evaluator settings. */
    private static final BigDecimal SERVICE_OWNED_TEMPERATURE = BigDecimal.ZERO;
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenNativeAdmissionPort admissions;
    private final PushGoldenPipelineRunPort runs;
    private final PushGoldenInferenceSettingsPort settings;
    private final PushGoldenPipelineStageStatePort stageStates;
    private final PushEvaluatorQualityCanonicalizer canonical;
    private final TransactionalOperator transactions;
    private final String workerId;
    private final Policy policy;

    @Autowired public PushGoldenNativeAdmissionService(PushProjectScopeAuthorizer projects,PermissionDecisionService permissions,
        PushGoldenNativeAdmissionPort admissions,PushGoldenPipelineRunPort runs,PushGoldenInferenceSettingsPort settings,
        PushGoldenPipelineStageStatePort stageStates,ObjectMapper mapper,
        ReactiveTransactionManager manager,PushGoldenWorkerIdentity identity,
        @Value("${app.pushquality.golden-pipeline-worker.context-tokens:32768}") int context,
        @Value("${app.pushquality.golden-pipeline-worker.maximum-output-tokens:8192}") int output,
        @Value("${app.pushquality.golden-pipeline-worker.timeout-seconds:600}") int timeout,
        @Value("${app.pushquality.golden-pipeline-worker.packet-size:10}") int packet,
        @Value("${app.pushquality.golden-pipeline-worker.maximum-attempts:5}") int attempts) {
        this(projects,permissions,admissions,runs,settings,stageStates,mapper,manager,identity.value(),
            new Policy(context,output,timeout,packet,attempts));
    }
    public PushGoldenNativeAdmissionService(PushProjectScopeAuthorizer projects,PermissionDecisionService permissions,
        PushGoldenNativeAdmissionPort admissions,PushGoldenPipelineRunPort runs,PushGoldenInferenceSettingsPort settings,
        PushGoldenPipelineStageStatePort stageStates,ObjectMapper mapper,
        ReactiveTransactionManager manager,String workerId,Policy policy) {
        this.projects=projects; this.permissions=permissions; this.admissions=admissions; this.runs=runs; this.settings=settings;
        this.stageStates=java.util.Objects.requireNonNull(stageStates,"stageStates");
        this.canonical=new PushEvaluatorQualityCanonicalizer(mapper);
        this.transactions=TransactionalOperator.create(manager); this.workerId=workerId; this.policy=policy;
    }

    public Mono<PushGoldenPipelineRunPort.Run> start(UUID project,UUID program,String idempotencyKey) {
        if (project==null || program==null || idempotencyKey==null || idempotencyKey.length()<16 || idempotencyKey.length()>128)
            return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST,"GOLDEN_NATIVE_START_INVALID"));
        String keyHash=PushEvaluatorQualityPolicyService.sha256Text(idempotencyKey);
        UUID runId=PushStableIds.forFact(program,"golden-pipeline-run",keyHash);
        return projects.requireProjectAccess(project).flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
            .thenReturn(UUID.fromString(identity.userId())))
            .flatMap(actor -> transactions.transactional(admissions.lockProgram(project,program)
                .then(admissions.find(project,runId).flatMap(existing -> runs.find(project,runId).map(PushGoldenPipelineRunPort.Run::replayed)))
                .switchIfEmpty(Mono.defer(() -> admissions.targets(project,program).collectList().flatMap(targets -> {
                    if (targets.isEmpty()) return Mono.error(failure("GOLDEN_NATIVE_TARGETS_REQUIRED"));
                    if (targets.stream().allMatch(target -> target.checkpoint()!=null
                        && target.checkpoint().failureCode()!=null))
                        return Mono.error(failure("GOLDEN_NATIVE_NO_RUNNABLE_TARGETS"));
                    return Flux.fromIterable(targets).concatMap(target -> resolve(project,target)).collectList()
                        .flatMap(resolved -> create(project,program,actor,runId,keyHash,resolved));
                })))));
    }
    private Mono<ResolvedTarget> resolve(UUID project,Target target) {
        return admissions.frozenControlSettings(project,target.datasetId()).flatMap(frozen ->
            admissions.roles(project,target.datasetId()).collectList().map(live -> {
                if (!policy.equals(frozen.policy())) throw failure("GOLDEN_NATIVE_RECOVERY_POLICY_DRIFT");
                if (frozen.settings().size()!=5 || !Set.copyOf(live).equals(frozen.settings().stream().map(RoleSettings::role)
                    .collect(java.util.stream.Collectors.toSet()))) throw failure("GOLDEN_NATIVE_MODEL_AUTHORITY_DRIFT");
                return new ResolvedTarget(target,frozen.settings());
            })).switchIfEmpty(Mono.defer(()->resolveNew(project,target)));
    }
    private Mono<ResolvedTarget> resolveNew(UUID project,Target target) {
        return admissions.roles(project,target.datasetId()).collectList().map(roles -> {
                if (roles.size()!=5 || !roles.stream().map(Role::role).collect(java.util.stream.Collectors.toSet())
                    .equals(Set.of("CURATOR","REVIEWER_A","REVIEWER_B","ADJUDICATOR","QA_LEAD")))
                    throw failure("GOLDEN_NATIVE_AUTHORITY_INCOMPLETE");
                List<RoleSettings> resolved=roles.stream().map(role -> {
                    var value=new Settings(role.provider(),role.model(),policy.contextTokens(),policy.maximumOutputTokens(),
                        SERVICE_OWNED_TEMPERATURE,policy.timeoutSeconds());
                    PushGoldenInferenceProtocol.validateSettings(value);
                    return new RoleSettings(role,value,"ROLE_DECLARATION",0L,0L);
                }).toList();
                return new ResolvedTarget(target,resolved);
            });
    }
    private Mono<PushGoldenPipelineRunPort.Run> create(UUID project,UUID program,UUID actor,UUID runId,String keyHash,List<ResolvedTarget> targets) {
        String configuration=canonical.sha256(Map.of("schemaVersion","native-golden-admission-v1","projectId",project,
            "programId",program,"policy",policy,"targets",targets));
        String request=canonical.sha256(Map.of("schemaVersion","native-golden-start-v1","projectId",project,"programId",program));
        Instant now=Instant.now();
        return runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(runId,project,program,configuration,request,keyHash,
            workerId,UUID.randomUUID(),targets.size(),now,now.plusSeconds(90))).flatMap(run -> {
            var lease=new Lease(project,program,run.id(),run.workerId(),run.fencingToken(),run.fenceGeneration());
            return Flux.fromIterable(targets).concatMap(target -> Flux.fromIterable(target.settings()).concatMap(role ->
                    settings.freeze(lease,target.target().datasetId(),role.role().role(),role.role().grantId(),role.settings())))
                .then(admissions.register(new Admission(run.id(),project,program,actor,policy,configuration),targets))
                .thenMany(Flux.fromIterable(targets).concatMap(target ->
                    admitBoundInputs(lease,target.target())))
                .then(runs.find(project,run.id()));
        });
    }

    /**
     * SOURCE and IMPORT here mean validation of the already admitted immutable
     * PostgreSQL inputs. They do not recreate a corpus or reinterpret a
     * historical import; the binding tables retain the exact IDs and hashes.
     */
    private Mono<Void> admitBoundInputs(Lease lease,Target target) {
        String sourceInput=canonical.sha256(Map.of(
            "schemaVersion","native-golden-source-binding-v1",
            "runId",lease.runId(),"datasetId",target.datasetId(),
            "admittedRevision",target.revision(),"sourceManifestHash",target.sourceHash(),
            "sourceCount",target.sourceCount()
        ));
        String importInput=canonical.sha256(Map.of(
            "schemaVersion","native-golden-import-binding-v1",
            "runId",lease.runId(),"datasetId",target.datasetId(),
            "sourceStageOutput",target.sourceHash(),"authorityManifestHash",target.authorityHash(),
            "sourceCount",target.sourceCount()
        ));
        String importOutput=canonical.sha256(Map.of(
            "schemaVersion","native-golden-import-binding-output-v1",
            "runId",lease.runId(),"datasetId",target.datasetId(),
            "sourceManifestHash",target.sourceHash(),"authorityManifestHash",target.authorityHash(),
            "sourceCount",target.sourceCount()
        ));
        return stageStates.bindInputSnapshot(lease,target.datasetId())
            .then(completeStage(lease,target.datasetId(),PushGoldenPipelineStageStatePort.Stage.SOURCE,
                sourceInput,target.sourceHash()))
            .then(completeStage(lease,target.datasetId(),PushGoldenPipelineStageStatePort.Stage.IMPORT,
                importInput,importOutput));
    }

    private Mono<Void> completeStage(Lease lease,UUID dataset,PushGoldenPipelineStageStatePort.Stage stage,
        String inputSha256,String outputSha256) {
        return stageStates.start(lease,dataset,stage,inputSha256)
            .flatMap(attempt->stageStates.succeed(lease,dataset,stage,attempt.attempt(),outputSha256)).then();
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code); }
}
