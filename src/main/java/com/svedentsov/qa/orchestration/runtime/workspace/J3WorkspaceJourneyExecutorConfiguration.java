package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyCommandReservationPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AnalysisStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AnalyzeCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ApprovalDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ApproveDefectCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.CreateDefectCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectDraft;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneyStage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ReproduceCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RetestCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RetestStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunPurpose;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.VerifiedRunReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyReplayReadPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyTransitionPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectRunReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectTrackerGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectTrackerReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.FailureClusterer;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.FlakinessHistoryPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.OfficialTestRunGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.ReproductionPlannerPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.RootCauseAnalyzerPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyEvidenceHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.DEFECT_CREATE;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.FAILURE_CLUSTER;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RETEST_RUN;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.ROOT_CAUSE;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RUN_RESULTS;

/**
 * Собирает J3 только при наличии всех правдивых производственных границ.
 * Отсутствующий источник прогонов, анализатор, трекер или точное подтверждение
 * оставляет соответствующую возможность незарегистрированной, поэтому J8
 * останавливает запуск до создания durable run.
 */
@Configuration(proxyBeanMethods = false)
public class J3WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({OfficialTestRunGateway.class, FlakinessHistoryPort.class,
            RootCauseAnalyzerPort.class, ReproductionPlannerPort.class,
            DefectTrackerGateway.class, DefectJourneyRepository.class,
            DefectJourneyReplayReadPort.class, DefectJourneyCommandReservationPort.class})
    @ConditionalOnMissingBean(DefectJourneyService.class)
    DefectJourneyService j3DefectJourneyService(
            OfficialTestRunGateway runGateway,
            FlakinessHistoryPort historyPort,
            RootCauseAnalyzerPort rootCausePort,
            ReproductionPlannerPort plannerPort,
            DefectTrackerGateway defectGateway,
            FailureClusterer clusterer,
            DefectRunReceiptVerifier runVerifier,
            DefectTrackerReceiptVerifier defectVerifier,
            DefectJourneyTransitionPolicy transitions,
            DefectJourneyRepository repository,
            DefectJourneyReplayReadPort replayReadPort,
            DefectJourneyCommandReservationPort reservationPort,
            DefectJourneyProperties properties
    ) {
        return new DefectJourneyService(
                runGateway, historyPort, rootCausePort, plannerPort, defectGateway,
                clusterer, runVerifier, defectVerifier, transitions, repository,
                replayReadPort, reservationPort, properties);
    }

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class,
            WorkspaceExecutionArtifactStore.class})
    J3WorkspaceArtifactSupport j3WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        return new J3WorkspaceArtifactSupport(contextReader, artifactStore, objectMapper);
    }

    @Bean
    @ConditionalOnBean({J3WorkspaceArtifactSupport.class, DefectJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j3NormalizeRunExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service
    ) {
        return new J3NormalizeRunExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J3WorkspaceArtifactSupport.class, DefectJourneyService.class,
            FlakinessHistoryPort.class})
    WorkspaceJourneyCapabilityContracts.Executor j3FailureClusterExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            FlakinessHistoryPort historyPort
    ) {
        return new J3FailureClusterExecutor(support, service, historyPort);
    }

    @Bean
    @ConditionalOnBean({J3WorkspaceArtifactSupport.class, DefectJourneyService.class})
    WorkspaceJourneyCapabilityContracts.Executor j3RootCauseExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service
    ) {
        return new J3RootCauseExecutor(support, service);
    }

    @Bean
    @ConditionalOnBean({J3WorkspaceArtifactSupport.class, DefectJourneyService.class,
            J3ReproductionAuthorizationBoundary.class, J3DefectApprovalBoundary.class,
            DefectTrackerGateway.class})
    WorkspaceJourneyCapabilityContracts.Executor j3ApprovedDefectExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            J3ReproductionAuthorizationBoundary reproductionBoundary,
            J3DefectApprovalBoundary approvalBoundary
    ) {
        return new J3ApprovedDefectExecutor(
                support, service, reproductionBoundary, approvalBoundary);
    }

    @Bean
    @ConditionalOnBean({J3WorkspaceArtifactSupport.class, DefectJourneyService.class,
            J3RetestAuthorizationBoundary.class, OfficialTestRunGateway.class})
    WorkspaceJourneyCapabilityContracts.Executor j3VerifiedRetestExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            J3RetestAuthorizationBoundary retestBoundary
    ) {
        return new J3VerifiedRetestExecutor(support, service, retestBoundary);
    }
}

/** Exact provider configuration for a new reproduction run, not the original run hash. */
interface J3ReproductionAuthorizationBoundary {

    Mono<Authorization> authorize(AuthorizationCommand command);

    record AuthorizationCommand(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            UUID requestId,
            Scope scope,
            JourneySnapshot analyzedSnapshot
    ) {
        public AuthorizationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(stepId, "stepId");
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(analyzedSnapshot, "analyzedSnapshot");
            if (analyzedSnapshot.stage() != JourneyStage.ANALYZED
                    || analyzedSnapshot.analysis().status() != AnalysisStatus.READY
                    || !workspaceId.equals(analyzedSnapshot.scope().workspaceId())
                    || !runId.equals(analyzedSnapshot.journeyId())) {
                throw new IllegalArgumentException(
                        "J3_REPRODUCTION_AUTHORIZATION_TARGET_INVALID");
            }
        }

        AuthorizationCommand(
                UUID workspaceId, UUID runId, UUID stepId,
                Scope scope, JourneySnapshot analyzedSnapshot
        ) {
            this(workspaceId, runId, stepId,
                    UUID.nameUUIDFromBytes(("j3-reproduction-request:" + runId + ":" + stepId)
                            .getBytes(StandardCharsets.UTF_8)),
                    scope, analyzedSnapshot);
        }
    }

    record Authorization(
            String configurationHash,
            EvidenceRef evidence,
            Instant authorizedAt
    ) {
        public Authorization {
            if (configurationHash == null || !configurationHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "J3_REPRODUCTION_CONFIGURATION_INVALID");
            }
            Objects.requireNonNull(evidence, "evidence");
            Objects.requireNonNull(authorizedAt, "authorizedAt");
        }
    }
}

/** Exact post-reproduction approval; a J8 start confirmation is not accepted here. */
interface J3DefectApprovalBoundary {

    Mono<Decision> authorize(AuthorizationCommand command);

    record AuthorizationCommand(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            UUID approvalId,
            Scope scope,
            JourneySnapshot reproducedSnapshot
    ) {
        public AuthorizationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(stepId, "stepId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(reproducedSnapshot, "reproducedSnapshot");
            if (reproducedSnapshot.stage() != JourneyStage.REPRODUCED
                    || !workspaceId.equals(reproducedSnapshot.scope().workspaceId())
                    || !runId.equals(reproducedSnapshot.journeyId())) {
                throw new IllegalArgumentException("J3_DEFECT_APPROVAL_TARGET_INVALID");
            }
        }
    }

    record Decision(
            UUID approvalId,
            String actorId,
            ApprovalDecision decision,
            EvidenceRef evidence,
            DefectDraft draft,
            Instant decidedAt
    ) {
        public Decision {
            Objects.requireNonNull(approvalId, "approvalId");
            if (actorId == null || actorId.isBlank() || actorId.length() > 160) {
                throw new IllegalArgumentException("J3_DEFECT_APPROVAL_ACTOR_INVALID");
            }
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(evidence, "evidence");
            Objects.requireNonNull(draft, "draft");
            Objects.requireNonNull(decidedAt, "decidedAt");
        }
    }
}

/** Server-verified fix commit and exact run configuration for a separate retest. */
interface J3RetestAuthorizationBoundary {

    Mono<Authorization> authorize(AuthorizationCommand command);

    record AuthorizationCommand(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            UUID requestId,
            Scope scope,
            JourneySnapshot defectSnapshot
    ) {
        public AuthorizationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(stepId, "stepId");
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(defectSnapshot, "defectSnapshot");
            if (defectSnapshot.stage() != JourneyStage.DEFECT_CREATED
                    || !workspaceId.equals(defectSnapshot.scope().workspaceId())
                    || !runId.equals(defectSnapshot.journeyId())) {
                throw new IllegalArgumentException("J3_RETEST_AUTHORIZATION_TARGET_INVALID");
            }
        }

        AuthorizationCommand(
                UUID workspaceId, UUID runId, UUID stepId,
                Scope scope, JourneySnapshot defectSnapshot
        ) {
            this(workspaceId, runId, stepId,
                    UUID.nameUUIDFromBytes(("j3-retest-request:" + runId + ":" + stepId)
                            .getBytes(StandardCharsets.UTF_8)),
                    scope, defectSnapshot);
        }
    }

    record Authorization(
            String fixedCommitHash,
            String configurationHash,
            EvidenceRef evidence,
            Instant authorizedAt
    ) {
        public Authorization {
            if (fixedCommitHash == null
                    || !fixedCommitHash.matches("(?:[0-9a-f]{40}|[0-9a-f]{64})")) {
                throw new IllegalArgumentException("J3_RETEST_FIX_COMMIT_INVALID");
            }
            if (configurationHash == null || !configurationHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("J3_RETEST_CONFIGURATION_INVALID");
            }
            Objects.requireNonNull(evidence, "evidence");
            Objects.requireNonNull(authorizedAt, "authorizedAt");
        }
    }
}

abstract class AbstractJ3Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J3WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ3Executor(J3WorkspaceArtifactSupport support, RequiredCapability capability, String id) {
        this.support = Objects.requireNonNull(support, "support");
        this.binding = new Binding(capability.id(), capability.version(), capability.type(), id);
    }

    @Override
    public final Binding binding() {
        return binding;
    }

    final Result result(Command command, String summary, Map<String, Object> artifacts) {
        if (!artifacts.keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))) {
            throw failed("J3_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
                "status", "PASSED",
                "evidenceHash", evidenceHash,
                "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }

    final WorkspaceJourneyCapabilityUnavailableException notEvaluated(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
    }
}

final class J3NormalizeRunExecutor extends AbstractJ3Executor {
    private final DefectJourneyService service;

    J3NormalizeRunExecutor(J3WorkspaceArtifactSupport support, DefectJourneyService service) {
        super(support, RUN_RESULTS, "j3-official-run-context-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.officialRun(command).map(official -> {
            AnalyzeCommand analyze = support.analyzeCommand(command, official);
            VerifiedRunReceipt receipt = service.verifyOriginalRun(analyze, official);
            return result(command, "Официальный запуск тестов повторно прочитан и проверен.",
                    support.artifacts("j3.normalized-run", new J3NormalizedRunArtifact(
                            "j3-normalized-run-v1", analyze, receipt)));
        });
    }
}

final class J3FailureClusterExecutor extends AbstractJ3Executor {
    private final DefectJourneyService service;
    private final FlakinessHistoryPort historyPort;

    J3FailureClusterExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            FlakinessHistoryPort historyPort
    ) {
        super(support, FAILURE_CLUSTER, "j3-verified-failure-clusters-v1");
        this.service = Objects.requireNonNull(service, "service");
        this.historyPort = Objects.requireNonNull(historyPort, "historyPort");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j3.normalized-run", J3NormalizedRunArtifact.class)
                .flatMap(source -> historyPort.load(
                                source.analyzeCommand().scope(), source.originalRun())
                        .defaultIfEmpty(List.of())
                        .map(history -> service.clusterVerified(
                                source.analyzeCommand(), source.originalRun(), List.copyOf(history)))
                        .flatMap(analysis -> {
                            if (!analysis.evaluated()) {
                                return service.completeAnalysisVerified(
                                                source.analyzeCommand(), analysis)
                                        .then(Mono.error(notEvaluated(analysis.reasonCode())));
                            }
                            return Mono.just(result(command,
                                    "Падения сгруппированы по проверенным данным запуска.",
                                    support.artifacts("j3.failure-clusters",
                                            new J3FailureAnalysisArtifact(
                                                    "j3-failure-analysis-v1",
                                                    source.analyzeCommand(), analysis))));
                        }));
    }
}

final class J3RootCauseExecutor extends AbstractJ3Executor {
    private final DefectJourneyService service;

    J3RootCauseExecutor(J3WorkspaceArtifactSupport support, DefectJourneyService service) {
        super(support, ROOT_CAUSE, "j3-evidence-bound-root-cause-v1");
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j3.failure-clusters", J3FailureAnalysisArtifact.class)
                .flatMap(source -> service.completeAnalysisVerified(
                        source.analyzeCommand(), source.analysis()))
                .flatMap(snapshot -> snapshot.analysis().status() == AnalysisStatus.READY
                        ? Mono.just(result(command,
                                "Причина и точный способ воспроизведения сохранены.",
                                support.artifacts("j3.root-cause", new J3RootCauseArtifact(
                                        "j3-root-cause-snapshot-v1", snapshot))))
                        : Mono.error(notEvaluated(snapshot.analysis().reasonCode())));
    }
}

final class J3ApprovedDefectExecutor extends AbstractJ3Executor {
    private final DefectJourneyService service;
    private final J3ReproductionAuthorizationBoundary reproductionBoundary;
    private final J3DefectApprovalBoundary approvalBoundary;

    J3ApprovedDefectExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            J3ReproductionAuthorizationBoundary reproductionBoundary,
            J3DefectApprovalBoundary approvalBoundary
    ) {
        super(support, DEFECT_CREATE, "j3-approved-defect-create-v1");
        this.service = Objects.requireNonNull(service, "service");
        this.reproductionBoundary = Objects.requireNonNull(
                reproductionBoundary, "reproductionBoundary");
        this.approvalBoundary = Objects.requireNonNull(approvalBoundary, "approvalBoundary");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j3.root-cause", J3RootCauseArtifact.class)
                .flatMap(source -> reproduce(command, source.snapshot()))
                .flatMap(reproduced -> approve(command, reproduced))
                .flatMap(approved -> create(command, approved))
                .map(created -> result(command, "Подтверждённый дефект создан и повторно прочитан из журнала дефектов.",
                        support.artifacts("j3.defect-receipt", new J3DefectReceiptArtifact(
                                "j3-defect-receipt-snapshot-v1", created))));
    }

    private Mono<JourneySnapshot> reproduce(Command command, JourneySnapshot snapshot) {
        if (snapshot.analysis().status() != AnalysisStatus.READY) {
            return Mono.error(notEvaluated(snapshot.analysis().reasonCode()));
        }
        J3ReproductionAuthorizationBoundary.AuthorizationCommand request =
                new J3ReproductionAuthorizationBoundary.AuthorizationCommand(
                        command.workspaceId(), command.runId(), command.stepId(),
                        support.stableUuid(command.runId(), command.stepId(),
                                "reproduction-request"), command.scope(), snapshot);
        Mono<J3ReproductionAuthorizationBoundary.Authorization> authorization =
                reproductionBoundary.authorize(request);
        if (authorization == null) {
            return Mono.error(failed(
                    "J3_REPRODUCTION_AUTHORIZATION_BOUNDARY_INVALID"));
        }
        return authorization.switchIfEmpty(Mono.error(notEvaluated(
                        "J3_REPRODUCTION_CONFIGURATION_MISSING")))
                .flatMap(claim -> {
                    String targetHash = support.reproductionTargetHash(
                            snapshot, claim.configurationHash());
                    EvidenceRef evidence = claim.evidence();
                    if (!evidence.verified()
                            || evidence.kind() != EvidenceKind.REPRODUCTION_PLAN
                            || !evidence.scopeHash().equals(snapshot.scope().scopeHash())
                            || !evidence.contentHash().equals(targetHash)
                            || evidence.observedAt().isBefore(snapshot.createdAt())
                            || evidence.observedAt().isAfter(claim.authorizedAt())
                            || claim.authorizedAt().isBefore(snapshot.createdAt())) {
                        return Mono.error(new SecurityException(
                                "J3_REPRODUCTION_AUTHORIZATION_EVIDENCE_INVALID"));
                    }
                    ReproduceCommand reproduce = new ReproduceCommand(
                            snapshot,
                            support.stableUuid(command.runId(), command.stepId(),
                                    "reproduction-request"),
                            support.stableUuid(command.runId(), command.stepId(),
                                    "reproduction-receipt"),
                            "j3-reproduce-" + command.stepId(),
                            claim.configurationHash(),
                            claim.authorizedAt());
                    return service.reproduce(reproduce);
                })
                .flatMap(result -> result.stage() == JourneyStage.REPRODUCED
                        ? Mono.just(result)
                        : Mono.error(notEvaluated(
                                "J3_REPRODUCTION_NOT_CONFIRMED")));
    }

    private Mono<JourneySnapshot> approve(Command command, JourneySnapshot reproduced) {
        UUID approvalId = support.stableUuid(command.runId(), command.stepId(), "defect-approval");
        J3DefectApprovalBoundary.AuthorizationCommand request =
                new J3DefectApprovalBoundary.AuthorizationCommand(
                        command.workspaceId(), command.runId(), command.stepId(), approvalId,
                        command.scope(), reproduced);
        Mono<J3DefectApprovalBoundary.Decision> decision = approvalBoundary.authorize(request);
        if (decision == null) {
            return Mono.error(failed("J3_DEFECT_APPROVAL_BOUNDARY_INVALID"));
        }
        return decision.switchIfEmpty(Mono.error(notEvaluated("J3_DEFECT_APPROVAL_MISSING")))
                .flatMap(claim -> {
                    if (!claim.approvalId().equals(approvalId)) {
                        return Mono.error(new SecurityException(
                                "J3_DEFECT_APPROVAL_ID_MISMATCH"));
                    }
                    ApproveDefectCommand approve = new ApproveDefectCommand(
                            reproduced, claim.approvalId(),
                            "j3-approve-defect-" + command.stepId(), claim.actorId(),
                            claim.decision(), claim.evidence(), claim.draft(), claim.decidedAt());
                    return service.approveDefect(approve);
                })
                .flatMap(result -> result.stage() == JourneyStage.DEFECT_APPROVED
                        ? Mono.just(result)
                        : Mono.error(notEvaluated("J3_DEFECT_REJECTED")));
    }

    private Mono<JourneySnapshot> create(Command command, JourneySnapshot approved) {
        CreateDefectCommand create = new CreateDefectCommand(
                approved,
                support.stableUuid(command.runId(), command.stepId(), "defect-create-request"),
                support.stableUuid(command.runId(), command.stepId(), "defect-create-receipt"),
                "j3-create-defect-" + command.stepId(),
                approved.createdAt());
        return service.createDefect(create);
    }
}

final class J3VerifiedRetestExecutor extends AbstractJ3Executor {
    private final DefectJourneyService service;
    private final J3RetestAuthorizationBoundary retestBoundary;

    J3VerifiedRetestExecutor(
            J3WorkspaceArtifactSupport support,
            DefectJourneyService service,
            J3RetestAuthorizationBoundary retestBoundary
    ) {
        super(support, RETEST_RUN, "j3-separate-official-retest-v1");
        this.service = Objects.requireNonNull(service, "service");
        this.retestBoundary = Objects.requireNonNull(retestBoundary, "retestBoundary");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j3.defect-receipt", J3DefectReceiptArtifact.class)
                .flatMap(source -> authorize(command, source.snapshot()))
                .flatMap(authorized -> service.retest(new RetestCommand(
                        authorized.snapshot(),
                        support.stableUuid(command.runId(), command.stepId(), "retest-request"),
                        support.stableUuid(command.runId(), command.stepId(), "retest-run-receipt"),
                        support.stableUuid(command.runId(), command.stepId(), "retest-receipt"),
                        "j3-retest-" + command.stepId(), authorized.claim().fixedCommitHash(),
                        authorized.claim().configurationHash(), authorized.claim().authorizedAt())))
                .flatMap(snapshot -> snapshot.retestReceipt()
                        .filter(receipt -> receipt.status() == RetestStatus.PASSED)
                        .isPresent()
                                ? Mono.just(snapshot)
                                : Mono.error(failed("J3_RETEST_NOT_PASSED")))
                .map(snapshot -> result(command,
                        "Отдельная официальная повторная проверка пройдена и подтверждена источником запуска.",
                        support.artifacts("j3.retest-receipt", new J3RetestReceiptArtifact(
                                "j3-retest-receipt-snapshot-v1", snapshot))));
    }

    private Mono<AuthorizedRetest> authorize(Command command, JourneySnapshot snapshot) {
        J3RetestAuthorizationBoundary.AuthorizationCommand request =
                new J3RetestAuthorizationBoundary.AuthorizationCommand(
                        command.workspaceId(), command.runId(), command.stepId(),
                        support.stableUuid(command.runId(), command.stepId(),
                                "retest-request"), command.scope(), snapshot);
        Mono<J3RetestAuthorizationBoundary.Authorization> authorization =
                retestBoundary.authorize(request);
        if (authorization == null) {
            return Mono.error(failed("J3_RETEST_AUTHORIZATION_BOUNDARY_INVALID"));
        }
        return authorization.switchIfEmpty(Mono.error(notEvaluated(
                        "J3_RETEST_FIX_BINDING_MISSING")))
                .map(claim -> {
                    String targetHash = support.retestTargetHash(
                            snapshot, claim.fixedCommitHash(), claim.configurationHash());
                    EvidenceRef evidence = claim.evidence();
                    if (!evidence.verified()
                            || evidence.kind() != EvidenceKind.RETEST
                            || !evidence.scopeHash().equals(snapshot.scope().scopeHash())
                            || !evidence.contentHash().equals(targetHash)
                            || evidence.observedAt().isBefore(snapshot.createdAt())
                            || evidence.observedAt().isAfter(claim.authorizedAt())
                            || claim.authorizedAt().isBefore(snapshot.createdAt())) {
                        throw new SecurityException("J3_RETEST_AUTHORIZATION_EVIDENCE_INVALID");
                    }
                    return new AuthorizedRetest(snapshot, claim);
                });
    }

    private record AuthorizedRetest(
            JourneySnapshot snapshot,
            J3RetestAuthorizationBoundary.Authorization claim
    ) {
    }
}

final class J3WorkspaceArtifactSupport {
    private static final Set<String> OUTER_FIELDS = Set.of(
            "schemaVersion", "artifactType", "summary", "value");
    private static final Set<String> RUN_CONTEXT_FIELDS = Set.of(
            "schemaVersion", "authoritativeRun");
    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper mapper;

    J3WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<AuthoritativeRun> officialRun(Command command) {
        List<ContextReference> references = command.authority()
                .orElseThrow(() -> new SecurityException("J3_RUN_AUTHORITY_MISSING"))
                .contextReferences().stream()
                .filter(reference -> "TEST_RUN_RECEIPT".equals(reference.kind()))
                .toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException("J3_RUN_REFERENCE_NOT_EXACT"));
        }
        return contextReader.read(command, references.getFirst()).map(validated -> {
            JsonNode payload = validated.payload();
            try {
                if (payload == null || !payload.isObject()
                        || !fields(payload).equals(RUN_CONTEXT_FIELDS)
                        || !"qa-context-test-run-receipt-v1".equals(
                                payload.path("schemaVersion").asText())
                        || !payload.path("authoritativeRun").isObject()) {
                    throw new SecurityException("J3_RUN_CONTEXT_SHAPE_INVALID");
                }
                AuthoritativeRun official = mapper.treeToValue(
                        payload.path("authoritativeRun"), AuthoritativeRun.class);
                DataScope scope = dataScope(command);
                if (official.binding().purpose() != RunPurpose.ORIGINAL
                        || !official.binding().scopeHash().equals(scope.scopeHash())
                        || !DefectJourneyHashing.runBindingHash(official.binding())
                                .equals(official.binding().bindingHash())) {
                    throw new SecurityException("J3_RUN_CONTEXT_BINDING_INVALID");
                }
                return official;
            } catch (SecurityException error) {
                throw error;
            } catch (Exception error) {
                SecurityException rejected = new SecurityException(
                        "J3_RUN_CONTEXT_DECODING_FAILED");
                rejected.initCause(error);
                throw rejected;
            }
        });
    }

    AnalyzeCommand analyzeCommand(Command command, AuthoritativeRun official) {
        DataScope scope = dataScope(command);
        return new AnalyzeCommand(
                command.runId(), scope,
                stableUuid(command.runId(), command.stepId(), "original-run-receipt"),
                official.locator(), official.binding().commitHash(),
                official.executedTestIds(), official.binding().configurationHash(),
                official.binding().sourceHash(), "j3-analyze-" + command.runId(),
                official.fetchedAt());
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
                .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException(
                    "J3_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        return artifactStore.find(reference.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J3_PARENT_ARTIFACT_MISSING")))
                .map(stored -> {
                    WorkspaceJourneyParentArtifactProvenance.requireExact(
                            command, reference, stored,
                            "J3_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                    return decode(stored.payloadJson(), artifactType, type);
                });
    }

    private <T> T decode(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                    || !"workspace-step-artifact-v1".equals(
                            root.path("schemaVersion").asText())
                    || !artifactType.equals(root.path("artifactType").asText())
                    || !root.path("summary").isTextual()
                    || root.path("summary").asText().isBlank()
                    || !root.path("value").isObject()) {
                throw new SecurityException("J3_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException(
                    "J3_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    DataScope dataScope(Command command) {
        return new DataScope(
                command.scope().tenantId(),
                command.scope().projectId().toString(),
                command.workspaceId());
    }

    Map<String, Object> artifacts(String key, Object value) {
        @SuppressWarnings("unchecked")
        Map<String, Object> mapped = mapper.convertValue(
                Objects.requireNonNull(value, "artifact value"), LinkedHashMap.class);
        return Map.of(Objects.requireNonNull(key, "artifact key"), mapped);
    }

    String retestTargetHash(
            JourneySnapshot snapshot,
            String fixedCommitHash,
            String configurationHash
    ) {
        return J3JourneyEvidenceHashing.retestTarget(
                mapper, snapshot, fixedCommitHash, configurationHash);
    }

    String reproductionTargetHash(
            JourneySnapshot snapshot,
            String configurationHash
    ) {
        return J3JourneyEvidenceHashing.reproductionTarget(
                mapper, snapshot, configurationHash);
    }

    String hash(Object value) {
        try {
            return sha256(mapper.writeValueAsBytes(value));
        } catch (Exception error) {
            throw new IllegalArgumentException("J3 evidence encoding failed", error);
        }
    }

    UUID stableUuid(Object... coordinates) {
        String canonical = "j3-deterministic-id-v1\n" + java.util.Arrays.stream(coordinates)
                .map(value -> Objects.toString(value, "<null>"))
                .reduce("", (left, right) -> left + right + '\0');
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}

record J3NormalizedRunArtifact(
        String schemaVersion,
        AnalyzeCommand analyzeCommand,
        VerifiedRunReceipt originalRun
) {
    J3NormalizedRunArtifact {
        if (!"j3-normalized-run-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J3_NORMALIZED_RUN_SCHEMA_INVALID");
        }
        Objects.requireNonNull(analyzeCommand, "analyzeCommand");
        Objects.requireNonNull(originalRun, "originalRun");
    }
}

record J3FailureAnalysisArtifact(
        String schemaVersion,
        AnalyzeCommand analyzeCommand,
        DefectJourneyService.VerifiedFailureAnalysis analysis
) {
    J3FailureAnalysisArtifact {
        if (!"j3-failure-analysis-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J3_FAILURE_ANALYSIS_SCHEMA_INVALID");
        }
        Objects.requireNonNull(analyzeCommand, "analyzeCommand");
        Objects.requireNonNull(analysis, "analysis");
    }
}

record J3RootCauseArtifact(String schemaVersion, JourneySnapshot snapshot) {
    J3RootCauseArtifact {
        if (!"j3-root-cause-snapshot-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J3_ROOT_CAUSE_SCHEMA_INVALID");
        }
        Objects.requireNonNull(snapshot, "snapshot");
    }
}

record J3DefectReceiptArtifact(String schemaVersion, JourneySnapshot snapshot) {
    J3DefectReceiptArtifact {
        if (!"j3-defect-receipt-snapshot-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J3_DEFECT_RECEIPT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.stage() != JourneyStage.DEFECT_CREATED
                || snapshot.defectReceipt().isEmpty()) {
            throw new IllegalArgumentException("J3_DEFECT_RECEIPT_SNAPSHOT_INVALID");
        }
    }
}

record J3RetestReceiptArtifact(String schemaVersion, JourneySnapshot snapshot) {
    J3RetestReceiptArtifact {
        if (!"j3-retest-receipt-snapshot-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J3_RETEST_RECEIPT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.stage() != JourneyStage.RETEST_PASSED
                || snapshot.retestReceipt().isEmpty()) {
            throw new IllegalArgumentException("J3_RETEST_RECEIPT_SNAPSHOT_INVALID");
        }
    }
}
