package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.J4DeploymentProofGate;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LocalBrowserReceiptCodec;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.SanitizedExploratoryArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionEffect;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionIntent;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.AllowedOrigin;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserScheme;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.DeploymentProof;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EnvironmentKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Finding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingSeverity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.InputDataClass;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.InputDescriptor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.JourneyState;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.RunCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizationStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizedText;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedHumanReview;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHumanReviewVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratorySafetyPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EMPTY_SHA256;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.BROWSER_SESSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.EXPLORATORY_CHARTER;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.FINDING_REVIEW;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.UI_AUDIT;

/** Условно регистрирует проверяемые шаги J4; ручной шаг не имеет локальной заглушки. */
@Configuration(proxyBeanMethods = false)
public class J4WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({WorkspaceExecutionArtifactStore.class,
            WorkspaceJourneyContextArtifactReader.class, ObjectMapper.class})
    J4WorkspaceArtifactSupport j4WorkspaceArtifactSupport(
            WorkspaceExecutionArtifactStore artifactStore,
            WorkspaceJourneyContextArtifactReader contextReader,
            ObjectMapper mapper
    ) {
        return new J4WorkspaceArtifactSupport(artifactStore, contextReader, mapper);
    }

    @Bean
    @ConditionalOnBean(DatabaseClient.class)
    J4WorkspaceStepScopeResolver j4WorkspaceStepScopeResolver(DatabaseClient database) {
        return new J4WorkspaceStepScopeResolver(database);
    }

    @Bean
    @ConditionalOnBean({J4WorkspaceArtifactSupport.class, J4WorkspaceStepScopeResolver.class,
            ExploratoryJourneyService.class, LoopbackTestAddressPolicy.class})
    WorkspaceJourneyCapabilityContracts.Executor j4CharterExecutor(
            J4WorkspaceArtifactSupport support,
            J4WorkspaceStepScopeResolver scopes,
            ExploratoryJourneyService service,
            LoopbackTestAddressPolicy addressPolicy
    ) {
        return new J4CharterExecutor(support, scopes, service, addressPolicy);
    }

    @Bean
    @ConditionalOnBean({J4WorkspaceArtifactSupport.class, J4WorkspaceStepScopeResolver.class,
            ExploratoryJourneyService.class, J4DeploymentProofGate.class})
    WorkspaceJourneyCapabilityContracts.Executor j4BrowserSessionExecutor(
            J4WorkspaceArtifactSupport support,
            J4WorkspaceStepScopeResolver scopes,
            ExploratoryJourneyService service,
            J4DeploymentProofGate deploymentProofGate
    ) {
        return new J4BrowserSessionExecutor(support, scopes, service, deploymentProofGate);
    }

    @Bean
    @ConditionalOnBean({J4WorkspaceArtifactSupport.class, SanitizedExploratoryArtifactStore.class,
            ExploratoryHashing.class})
    WorkspaceJourneyCapabilityContracts.Executor j4UiAuditExecutor(
            J4WorkspaceArtifactSupport support,
            SanitizedExploratoryArtifactStore artifacts,
            ExploratoryHashing hashing
    ) {
        return new J4UiAuditExecutor(support, artifacts, hashing);
    }

    @Bean
    @ConditionalOnBean({J4WorkspaceArtifactSupport.class, ExploratoryJourneyService.class,
            ExploratoryHumanReviewVerifier.class, J4HumanReviewClaimSource.class})
    WorkspaceJourneyCapabilityContracts.Executor j4FindingReviewExecutor(
            J4WorkspaceArtifactSupport support,
            ExploratoryJourneyService service,
            J4HumanReviewClaimSource reviewClaims
    ) {
        return new J4FindingReviewExecutor(support, service, reviewClaims);
    }
}

abstract class AbstractJ4Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J4WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ4Executor(J4WorkspaceArtifactSupport support, RequiredCapability capability, String id) {
        this.support = Objects.requireNonNull(support, "support");
        this.binding = new Binding(capability.id(), capability.version(), capability.type(), id);
    }

    @Override public final Binding binding() { return binding; }

    final Result result(Command command, String summary, Map<String, Object> artifacts) {
        if (!artifacts.keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))) {
            throw failed("J4_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
                "status", "PASSED", "evidenceHash", evidenceHash,
                "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }
}

final class J4CharterExecutor extends AbstractJ4Executor {
    private static final List<BrowserActionKind> ACTIONS = List.of(
            BrowserActionKind.READ_PAGE,
            BrowserActionKind.ACCESSIBILITY_SCAN,
            BrowserActionKind.TAKE_SCREENSHOT,
            BrowserActionKind.CAPTURE_HAR,
            BrowserActionKind.READ_CONSOLE);

    private final J4WorkspaceStepScopeResolver scopes;
    private final ExploratoryJourneyService service;
    private final LoopbackTestAddressPolicy addressPolicy;

    J4CharterExecutor(
            J4WorkspaceArtifactSupport support,
            J4WorkspaceStepScopeResolver scopes,
            ExploratoryJourneyService service,
            LoopbackTestAddressPolicy addressPolicy
    ) {
        super(support, EXPLORATORY_CHARTER, "j4-local-read-only-charter-v2");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.service = Objects.requireNonNull(service, "service");
        this.addressPolicy = Objects.requireNonNull(addressPolicy, "addressPolicy");
    }

    @Override public Mono<Result> execute(Command command) {
        return Mono.zip(scopes.resolve(command), support.j4Context(command))
                .flatMap(tuple -> {
            J4DurableStepScope scope = tuple.getT1();
            J4CapturedContext captured = tuple.getT2();
            J4CapturedCharter charter = captured.charter();
            URI start = URI.create(charter.startUrl());
            BrowserScheme scheme = BrowserScheme.valueOf(start.getScheme().toUpperCase(java.util.Locale.ROOT));
            int port = start.getPort() > 0 ? start.getPort() : scheme == BrowserScheme.HTTPS ? 443 : 80;
            AllowedOrigin origin = new AllowedOrigin(scheme, start.getHost(), port, false);
            addressPolicy.validate(List.of(origin), start.toASCIIString());
            String exactOrigin = start.getScheme().toLowerCase(java.util.Locale.ROOT)
                    + "://" + start.getHost() + ":" + port;
            if (!exactOrigin.equals(charter.allowedOrigin())
                    || !captured.environment().projectId().equals(command.scope().projectId())
                    || scope.frozenAt().isBefore(captured.environment().validFrom())
                    || !scope.frozenAt().isBefore(captured.environment().expiresAt())
                    || !"LOCAL_READ_ONLY".equals(captured.environment().environmentClass())
                    || !captured.environment().allowedDataClasses().equals(Set.of("NONE"))) {
                throw failed("J4_CAPTURED_ENVIRONMENT_BINDING_INVALID");
            }
            List<BrowserActionKind> actions = charter.allowedActions().stream()
                    .map(BrowserActionKind::valueOf).toList();
            if (actions.isEmpty() || !ACTIONS.containsAll(actions)) {
                throw failed("J4_CAPTURED_ACTIONS_INVALID");
            }
            UUID journeyId = support.stableUuid(command.workspaceId(), command.runId(), "j4-journey");
            UUID planId = support.stableUuid(command.workspaceId(), command.runId(), "j4-plan");
            PrepareCommand prepare = new PrepareCommand(
                    journeyId, planId, scope.scope(),
                    support.sanitized(charter.objective()),
                    EnvironmentKind.LOCAL, start.toASCIIString(), List.of(origin), actions,
                    List.of(InputDataClass.NONE),
                    charter.expectedChecks().stream().map(support::sanitized).toList(),
                    charter.stopConditions().stream().map(support::sanitized).toList(),
                    java.time.Duration.ofMinutes(charter.timeboxMinutes()),
                    ExploratorySafetyPolicy.POLICY_VERSION,
                    scope.frozenAt());
            return service.prepare(prepare).map(plan -> new J4CharterArtifact(
                    "j4-test-charter-v2",
                    charter.deploymentRevision(),
                    charter.deploymentEvidenceHash(),
                    plan));
        }).map(charter -> result(command, "A bounded local read-only exploration charter was persisted.",
                support.artifacts("j4.test-charter",
                        charter)));
    }
}

final class J4BrowserSessionExecutor extends AbstractJ4Executor {
    private final J4WorkspaceStepScopeResolver scopes;
    private final ExploratoryJourneyService service;
    private final J4DeploymentProofGate deploymentProofGate;

    J4BrowserSessionExecutor(
            J4WorkspaceArtifactSupport support,
            J4WorkspaceStepScopeResolver scopes,
            ExploratoryJourneyService service,
            J4DeploymentProofGate deploymentProofGate
    ) {
        super(support, BROWSER_SESSION, "j4-local-isolated-playwright-run-v2");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.service = Objects.requireNonNull(service, "service");
        this.deploymentProofGate = Objects.requireNonNull(
                deploymentProofGate, "deploymentProofGate");
    }

    @Override public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j4.test-charter", J4CharterArtifact.class),
                scopes.resolve(command)
        ).flatMap(tuple -> {
                    J4CharterArtifact charter = tuple.getT1();
                    J4DurableStepScope durableScope = tuple.getT2();
                    ExplorationPlan plan = charter.plan();
                    if (!durableScope.scope().equals(plan.scope())) {
                        throw failed("J4_BROWSER_SCOPE_BINDING_INVALID");
                    }
                    List<BrowserActionKind> kinds = plan.allowedActions();
                    List<ActionIntent> actions = new ArrayList<>();
                    for (int index = 0; index < kinds.size(); index++) {
                        BrowserActionKind kind = kinds.get(index);
                        actions.add(new ActionIntent(
                                support.stableUuid(plan.journeyId(), command.runId(), index + 1, kind),
                                index + 1, kind, ActionEffect.READ_ONLY, plan.startUri(), EMPTY_SHA256,
                                new InputDescriptor(InputDataClass.NONE, 0, EMPTY_SHA256),
                                durableScope.frozenAt()));
                    }
                    UUID runId = support.stableUuid(plan.journeyId(), command.runId(), "j4-browser-run");
                    DeploymentProof capturedProof = new DeploymentProof(
                            charter.deploymentRevision(), charter.deploymentEvidenceHash());
                    return deploymentProofGate.verifyThen(capturedProof, plan.startUri(),
                            () -> service.run(new RunCommand(
                                    runId, plan, actions, durableScope.frozenAt())))
                            .map(run -> {
                    if (run.state() != JourneyState.COMPLETED) {
                        throw failed("J4_BROWSER_RUN_" + run.state().name());
                    }
                    List<BrowserArtifactClaim> artifacts = run.trace().stream()
                            .flatMap(entry -> entry.receipt().claim().artifacts().stream()).toList();
                    return result(command, "The isolated browser run completed with verified cleanup and evidence.",
                            support.artifacts(
                                    "j4.browser-action-trace", new J4BrowserTraceArtifact(
                                            "j4-browser-trace-v2",
                                            charter.deploymentRevision(),
                                            charter.deploymentEvidenceHash(), run),
                                    "j4.browser-artifacts", new J4BrowserArtifactsArtifact(
                                            "j4-browser-artifacts-v2",
                                            charter.deploymentRevision(),
                                            charter.deploymentEvidenceHash(),
                                            run.runHash(), run.traceHash(), artifacts)));
                            });
                });
    }
}

final class J4UiAuditExecutor extends AbstractJ4Executor {
    private static final Set<String> COUNT_FIELDS = Set.of(
            "imagesWithoutAlt", "inputsWithoutLabel", "buttonsWithoutName", "headings", "landmarks");

    private final SanitizedExploratoryArtifactStore artifacts;
    private final ExploratoryIntegrity integrity;

    J4UiAuditExecutor(
            J4WorkspaceArtifactSupport support,
            SanitizedExploratoryArtifactStore artifacts,
            ExploratoryHashing hashing
    ) {
        super(support, UI_AUDIT, "j4-source-reread-structural-ui-audit-v2");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.integrity = new ExploratoryIntegrity(Objects.requireNonNull(hashing, "hashing"));
    }

    @Override public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j4.browser-action-trace", J4BrowserTraceArtifact.class),
                support.parent(command, "j4.browser-artifacts", J4BrowserArtifactsArtifact.class)
        ).map(tuple -> {
            J4BrowserTraceArtifact trace = tuple.getT1();
            ExplorationRun run = trace.run();
            J4BrowserArtifactsArtifact evidence = tuple.getT2();
            integrity.requireRun(run);
            List<BrowserArtifactClaim> runArtifacts = run.trace().stream()
                    .flatMap(entry -> entry.receipt().claim().artifacts().stream()).toList();
            if (run.state() != JourneyState.COMPLETED
                    || !evidence.runHash().equals(run.runHash())
                    || !evidence.traceHash().equals(run.traceHash())
                    || !trace.proof().equals(evidence.proof())
                    || !evidence.artifacts().equals(runArtifacts)) {
                throw failed("J4_AUDIT_RUN_BINDING_INVALID");
            }
            List<BrowserArtifactClaim> accessibility = evidence.artifacts().stream()
                    .filter(item -> item.kind() == EvidenceKind.ACCESSIBILITY).toList();
            if (accessibility.size() != 1) throw failed("J4_ACCESSIBILITY_EVIDENCE_NOT_EXACT");
            BrowserArtifactClaim artifact = accessibility.getFirst();
            byte[] bytes = artifacts.readVerified(artifact);
            Map<String, Integer> counts = support.accessibilityCounts(bytes, COUNT_FIELDS);
            UUID actionId = run.trace().stream()
                    .filter(entry -> entry.receipt().claim().artifacts().stream()
                            .anyMatch(item -> item.artifactId().equals(artifact.artifactId())))
                    .map(entry -> entry.intent().actionId()).findFirst()
                    .orElseThrow(() -> failed("J4_ACCESSIBILITY_ACTION_MISSING"));
            List<J4AuditCandidate> candidates = candidates(run, artifact, actionId, counts);
            J4UiAuditArtifact audit = new J4UiAuditArtifact(
                    "j4-ui-audit-v2",
                    evidence.deploymentRevision(), evidence.deploymentEvidenceHash(),
                    run, run.runHash(), run.traceHash(), artifact.artifactId(),
                    artifact.safeContentHash(), counts, "REQUIRES_HUMAN_REVIEW", candidates);
            return result(command, "Structural accessibility evidence was reread; UX heuristics require a person.",
                    support.artifacts("j4.ui-audit", audit));
        });
    }

    private List<J4AuditCandidate> candidates(
            ExplorationRun run,
            BrowserArtifactClaim artifact,
            UUID actionId,
            Map<String, Integer> counts
    ) {
        List<J4AuditCandidate> result = new ArrayList<>();
        addIfPositive(result, run, artifact, actionId, "imagesWithoutAlt",
                counts.get("imagesWithoutAlt"), "Images without alt text", "Every meaningful image has alt text.");
        addIfPositive(result, run, artifact, actionId, "inputsWithoutLabel",
                counts.get("inputsWithoutLabel"), "Inputs without labels", "Every input has a programmatic label.");
        addIfPositive(result, run, artifact, actionId, "buttonsWithoutName",
                counts.get("buttonsWithoutName"), "Buttons without an accessible name",
                "Every button has an accessible name.");
        if (counts.get("headings") == 0) {
            result.add(candidate(run, artifact, actionId, "headings", FindingSeverity.LOW,
                    "No headings detected", "The sanitized structural scan counted zero headings.",
                    "The page has a meaningful heading structure."));
        }
        if (counts.get("landmarks") == 0) {
            result.add(candidate(run, artifact, actionId, "landmarks", FindingSeverity.LOW,
                    "No landmarks detected", "The sanitized structural scan counted zero landmarks.",
                    "The page exposes meaningful structural landmarks."));
        }
        result.add(candidate(run, artifact, actionId, "manual-ux", FindingSeverity.LOW,
                "Manual UX heuristic review required",
                "Automated structural evidence cannot prove usability heuristics.",
                "A person reviews and reproduces every UX observation before confirmation."));
        return List.copyOf(result);
    }

    private void addIfPositive(
            List<J4AuditCandidate> target,
            ExplorationRun run,
            BrowserArtifactClaim artifact,
            UUID actionId,
            String code,
            int count,
            String title,
            String expected
    ) {
        if (count > 0) {
            target.add(candidate(run, artifact, actionId, code, FindingSeverity.MEDIUM,
                    title, "The sanitized structural scan counted " + count + " matching elements.", expected));
        }
    }

    private J4AuditCandidate candidate(
            ExplorationRun run,
            BrowserArtifactClaim artifact,
            UUID actionId,
            String code,
            FindingSeverity severity,
            String title,
            String observed,
            String expected
    ) {
        return new J4AuditCandidate(
                support.stableUuid(run.runId(), artifact.artifactId(), code), severity,
                support.sanitized(title), support.sanitized(observed), support.sanitized(expected),
                actionId, artifact.artifactId());
    }
}

final class J4FindingReviewExecutor extends AbstractJ4Executor {
    private final ExploratoryJourneyService service;
    private final J4HumanReviewClaimSource reviewClaims;

    J4FindingReviewExecutor(
            J4WorkspaceArtifactSupport support,
            ExploratoryJourneyService service,
            J4HumanReviewClaimSource reviewClaims
    ) {
        super(support, FINDING_REVIEW, "j4-verified-human-finding-review-v2");
        this.service = Objects.requireNonNull(service, "service");
        this.reviewClaims = Objects.requireNonNull(reviewClaims, "reviewClaims");
    }

    @Override public Mono<Result> execute(Command command) {
        return support.parent(command, "j4.ui-audit", J4UiAuditArtifact.class)
                .flatMap(audit -> {
                    ExplorationRun run = audit.run();
                    if (!audit.runHash().equals(run.runHash())
                            || !audit.traceHash().equals(run.traceHash())) {
                        throw failed("J4_FINDINGS_AUDIT_BINDING_INVALID");
                    }
                    List<Finding> findings = audit.candidates().stream().map(candidate -> new Finding(
                            candidate.findingId(), candidate.severity(), candidate.title(),
                            candidate.observed(), candidate.expected(),
                            List.of(candidate.actionId()), List.of(candidate.artifactId()))).toList();
                    FindingCommand findingCommand = new FindingCommand(
                            support.stableUuid(run.runId(), "j4-findings-package"),
                            run, findings, run.finishedAt());
                    return service.recordFindings(findingCommand)
                            .flatMap(found -> verifiedReview(
                                    command, run, audit.proof(), found));
                })
                .map(reviewed -> result(command,
                        "Every candidate finding received a source-verified human decision.",
                        support.artifacts("j4.findings", reviewed)));
    }

    private Mono<J4ReviewedFindingsArtifact> verifiedReview(
            Command command,
            ExplorationRun run,
            J4DeploymentProofBinding deploymentProof,
            FindingPackage findings
    ) {
        Mono<HumanReviewClaim> source = reviewClaims.claim(
                new J4HumanReviewClaimSource.ClaimCommand(
                        command.runId(), command.stepId(), findings));
        if (source == null) return Mono.error(failed("J4_HUMAN_REVIEW_SOURCE_INVALID"));
        return source.switchIfEmpty(Mono.error(failed("J4_HUMAN_REVIEW_CLAIM_MISSING")))
                .flatMap(claim -> service.reviewFindings(run, findings, claim))
                .map(review -> new J4ReviewedFindingsArtifact(
                        "j4-reviewed-findings-v2",
                        deploymentProof.deploymentRevision(),
                        deploymentProof.deploymentEvidenceHash(),
                        findings, review));
    }
}

final class J4WorkspaceStepScopeResolver {
    private final DatabaseClient database;

    J4WorkspaceStepScopeResolver(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    Mono<J4DurableStepScope> resolve(Command command) {
        return database.sql("""
                SELECT run.board_id, workspace.task_id, step.created_at
                FROM agent_task_workspace_runs run
                JOIN agent_task_workspaces workspace ON workspace.id = run.workspace_id
                JOIN agent_task_workspace_run_steps step ON step.run_id = run.id
                WHERE run.id = :runId
                  AND run.workspace_id = :workspaceId
                  AND run.route_journey = 'J4_EXPLORATORY_UI'
                  AND run.tenant_id = :tenantId
                  AND run.project_id = :projectId
                  AND run.session_id = :sessionId
                  AND step.id = :stepId
                  AND step.step_key = :stepKey
                  AND step.capability_id = :capabilityId
                  AND step.capability_version = :capabilityVersion
                  AND step.capability_type = :capabilityType
                  AND step.input_hash = :inputHash
                  AND workspace.task_id IS NOT NULL
                  AND workspace.task_board_id = run.board_id
                """)
                .bind("runId", command.runId())
                .bind("workspaceId", command.workspaceId())
                .bind("tenantId", command.scope().tenantId())
                .bind("projectId", command.scope().projectId())
                .bind("sessionId", command.scope().sessionId())
                .bind("stepId", command.stepId())
                .bind("stepKey", command.stepKey())
                .bind("capabilityId", command.binding().capabilityId())
                .bind("capabilityVersion", Integer.toString(command.binding().capabilityVersion()))
                .bind("capabilityType", command.binding().capabilityType().name())
                .bind("inputHash", command.inputHash())
                .map((row, metadata) -> new J4DurableStepScope(
                        new com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope(
                                command.workspaceId(), row.get("board_id", UUID.class),
                                row.get("task_id", UUID.class)),
                        row.get("created_at", Instant.class)))
                .one()
                .switchIfEmpty(Mono.error(new SecurityException("J4_DURABLE_STEP_SCOPE_MISSING")));
    }
}

record J4DurableStepScope(
        com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope scope,
        Instant frozenAt
) {
    J4DurableStepScope {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(frozenAt, "frozenAt");
    }
}

final class J4WorkspaceArtifactSupport {
    private static final Set<String> OUTER_FIELDS = Set.of(
            "schemaVersion", "artifactType", "summary", "value");
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final ObjectMapper mapper;

    J4WorkspaceArtifactSupport(
            WorkspaceExecutionArtifactStore artifactStore,
            WorkspaceJourneyContextArtifactReader contextReader,
            ObjectMapper objectMapper
    ) {
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<J4CapturedContext> j4Context(Command command) {
        List<com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference>
                charterReferences = context(command, ContextKind.EXPLORATION_CHARTER);
        List<com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference>
                environmentReferences = context(command, ContextKind.ALLOWED_ENVIRONMENT);
        if (charterReferences.size() != 1 || environmentReferences.size() != 1) {
            return Mono.error(new SecurityException("J4_CONTEXT_REFERENCES_NOT_EXACT"));
        }
        return Mono.zip(
                contextReader.read(command, charterReferences.getFirst()),
                contextReader.read(command, environmentReferences.getFirst())
        ).map(tuple -> {
            try {
                JsonNode payload = tuple.getT1().payload();
                Set<String> expected = Set.of(
                        "schemaVersion", "objective", "startUrl", "allowedOrigin",
                        "expectedChecks", "stopConditions", "timeboxMinutes",
                        "allowedActions", "environmentLabel", "policyVersion",
                        "deploymentRevision", "deploymentEvidenceHash", "capturedAt");
                if (payload == null || !payload.isObject() || !fields(payload).equals(expected)
                        || !"qa-context-exploration-charter-v2".equals(
                        payload.path("schemaVersion").asText())
                        || tuple.getT2().allowedEnvironment() == null) {
                    throw new SecurityException("J4_CAPTURED_CONTEXT_SHAPE_INVALID");
                }
                J4CapturedCharter charter = mapper.treeToValue(payload, J4CapturedCharter.class);
                if (!"j4-local-read-only-context-v2".equals(charter.policyVersion())) {
                    throw new SecurityException("J4_CAPTURED_POLICY_VERSION_INVALID");
                }
                return new J4CapturedContext(charter, tuple.getT2().allowedEnvironment());
            } catch (SecurityException error) {
                throw error;
            } catch (Exception error) {
                throw new SecurityException("J4_CAPTURED_CONTEXT_DECODING_FAILED", error);
            }
        });
    }

    private List<com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference>
    context(Command command, ContextKind kind) {
        return command.authority()
                .orElseThrow(() -> new SecurityException("J4_RUN_AUTHORITY_MISSING"))
                .contextReferences().stream()
                .filter(reference -> kind.name().equals(reference.kind()))
                .toList();
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
                .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException(
                    "J4_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        return artifactStore.find(reference.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException("J4_PARENT_ARTIFACT_MISSING")))
                .map(stored -> {
                WorkspaceJourneyParentArtifactProvenance.requireExact(
                        command, reference, stored,
                        "J4_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                    return decode(stored.payloadJson(), artifactType, type);
                });
    }

    private <T> T decode(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                    || !"workspace-step-artifact-v1".equals(root.path("schemaVersion").asText())
                    || !artifactType.equals(root.path("artifactType").asText())
                    || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                    || !root.path("value").isObject()) {
                throw new SecurityException("J4_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException("J4_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    Map<String, Integer> accessibilityCounts(byte[] bytes, Set<String> expectedFields) {
        try {
            JsonNode root = mapper.readTree(bytes);
            JsonNode entries = root.path("entries");
            if (!"j4-sanitized-accessibility-v1".equals(root.path("schemaVersion").asText())
                    || !entries.isArray() || entries.size() != 1
                    || !entries.get(0).path("counts").isObject()
                    || !fields(entries.get(0).path("counts")).equals(expectedFields)) {
                throw new SecurityException("J4_ACCESSIBILITY_DOCUMENT_SHAPE_INVALID");
            }
            Map<String, Integer> result = new LinkedHashMap<>();
            for (String field : expectedFields) {
                JsonNode value = entries.get(0).path("counts").path(field);
                if (!value.canConvertToInt() || value.intValue() < 0 || value.intValue() > 1_000_000) {
                    throw new SecurityException("J4_ACCESSIBILITY_COUNT_INVALID:" + field);
                }
                result.put(field, value.intValue());
            }
            return Map.copyOf(result);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J4_ACCESSIBILITY_DOCUMENT_INVALID", error);
        }
    }

    SanitizedText sanitized(String value) {
        String text = Objects.requireNonNull(value, "value");
        return new SanitizedText(text, SanitizationStatus.CLEAN,
                LocalBrowserReceiptCodec.sha256("j4-built-in-safe-text-v1\n" + text));
    }

    Map<String, Object> artifacts(Object... pairs) {
        if (pairs == null || pairs.length == 0 || pairs.length % 2 != 0) {
            throw new IllegalArgumentException("J4 artifact pairs are invalid");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            String key = Objects.toString(pairs[index], "");
            @SuppressWarnings("unchecked")
            Map<String, Object> value = mapper.convertValue(
                    Objects.requireNonNull(pairs[index + 1], "artifact value"), LinkedHashMap.class);
            if (result.put(key, value) != null) throw new IllegalArgumentException("J4 artifact duplicated");
        }
        return Map.copyOf(result);
    }

    String hash(Object value) {
        try {
            return sha256(mapper.writeValueAsBytes(value));
        } catch (Exception error) {
            throw new IllegalArgumentException("J4 evidence encoding failed", error);
        }
    }

    UUID stableUuid(Object... coordinates) {
        String canonical = "j4-deterministic-id-v1\n" + java.util.Arrays.stream(coordinates)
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
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}

record J4CapturedCharter(
        String schemaVersion,
        String objective,
        String startUrl,
        String allowedOrigin,
        List<String> expectedChecks,
        List<String> stopConditions,
        int timeboxMinutes,
        List<String> allowedActions,
        String environmentLabel,
        String policyVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        Instant capturedAt
) {
    J4CapturedCharter {
        if (!"qa-context-exploration-charter-v2".equals(schemaVersion)) {
            throw new IllegalArgumentException("J4_CAPTURED_CHARTER_SCHEMA_INVALID");
        }
        objective = requiredText(objective, "objective", 2_000);
        startUrl = requiredText(startUrl, "startUrl", 2_048);
        allowedOrigin = requiredText(allowedOrigin, "allowedOrigin", 512);
        expectedChecks = bounded(expectedChecks, 20, "expectedChecks");
        stopConditions = bounded(stopConditions, 20, "stopConditions");
        allowedActions = bounded(allowedActions, 16, "allowedActions");
        environmentLabel = requiredText(environmentLabel, "environmentLabel", 160);
        policyVersion = requiredText(policyVersion, "policyVersion", 80);
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        Objects.requireNonNull(capturedAt, "capturedAt");
        if (timeboxMinutes < 1 || timeboxMinutes > 240) {
            throw new IllegalArgumentException("J4_CAPTURED_TIMEBOX_INVALID");
        }
    }

    private static List<String> bounded(List<String> values, int maximum, String field) {
        List<String> result = List.copyOf(values == null ? List.of() : values);
        if (result.isEmpty() || result.size() > maximum
                || result.stream().anyMatch(value -> value == null || value.isBlank())
                || result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException("J4_CAPTURED_LIST_INVALID:" + field);
        }
        return result;
    }

    private static String requiredText(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum) {
            throw new IllegalArgumentException("J4_CAPTURED_TEXT_INVALID:" + field);
        }
        return result;
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}

record J4CapturedContext(
        J4CapturedCharter charter,
        WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext environment
) {
    J4CapturedContext {
        Objects.requireNonNull(charter, "charter");
        Objects.requireNonNull(environment, "environment");
    }
}

record J4DeploymentProofBinding(
        String deploymentRevision,
        String deploymentEvidenceHash
) {
    J4DeploymentProofBinding {
        if (deploymentRevision == null
                || !deploymentRevision.matches("(?:[0-9a-f]{40}|[0-9a-f]{64})")
                || deploymentEvidenceHash == null
                || !deploymentEvidenceHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J4_DEPLOYMENT_PROOF_INVALID");
        }
    }
}

record J4CharterArtifact(
        String schemaVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        ExplorationPlan plan
) {
    J4CharterArtifact {
        if (!"j4-test-charter-v2".equals(schemaVersion))
            throw new IllegalArgumentException("J4_CHARTER_SCHEMA_INVALID");
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        Objects.requireNonNull(plan, "plan");
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}

record J4BrowserTraceArtifact(
        String schemaVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        ExplorationRun run
) {
    J4BrowserTraceArtifact {
        if (!"j4-browser-trace-v2".equals(schemaVersion))
            throw new IllegalArgumentException("J4_TRACE_SCHEMA_INVALID");
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        Objects.requireNonNull(run, "run");
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}

record J4BrowserArtifactsArtifact(
        String schemaVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        String runHash,
        String traceHash,
        List<BrowserArtifactClaim> artifacts
) {
    J4BrowserArtifactsArtifact {
        if (!"j4-browser-artifacts-v2".equals(schemaVersion))
            throw new IllegalArgumentException("J4_BROWSER_ARTIFACT_SCHEMA_INVALID");
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        requireHash(runHash, "runHash");
        requireHash(traceHash, "traceHash");
        artifacts = List.copyOf(artifacts == null ? List.of() : artifacts);
        if (artifacts.isEmpty() || artifacts.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("J4_BROWSER_ARTIFACTS_EMPTY");
        if (artifacts.stream().map(BrowserArtifactClaim::artifactId).distinct().count()
                != artifacts.size()) {
            throw new IllegalArgumentException("J4_BROWSER_ARTIFACTS_DUPLICATED");
        }
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException(field + " invalid");
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}

record J4AuditCandidate(
        UUID findingId,
        FindingSeverity severity,
        SanitizedText title,
        SanitizedText observed,
        SanitizedText expected,
        UUID actionId,
        UUID artifactId
) {
    J4AuditCandidate {
        Objects.requireNonNull(findingId, "findingId");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(observed, "observed");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actionId, "actionId");
        Objects.requireNonNull(artifactId, "artifactId");
    }
}

record J4UiAuditArtifact(
        String schemaVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        ExplorationRun run,
        String runHash,
        String traceHash,
        UUID accessibilityArtifactId,
        String accessibilityContentHash,
        Map<String, Integer> structuralCounts,
        String uxHeuristicsStatus,
        List<J4AuditCandidate> candidates
) {
    J4UiAuditArtifact {
        if (!"j4-ui-audit-v2".equals(schemaVersion))
            throw new IllegalArgumentException("J4_UI_AUDIT_SCHEMA_INVALID");
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        Objects.requireNonNull(run, "run");
        if (runHash == null || !runHash.matches("[0-9a-f]{64}")
                || traceHash == null || !traceHash.matches("[0-9a-f]{64}")
                || accessibilityContentHash == null
                || !accessibilityContentHash.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("J4_UI_AUDIT_HASH_INVALID");
        if (!runHash.equals(run.runHash()) || !traceHash.equals(run.traceHash()))
            throw new IllegalArgumentException("J4_UI_AUDIT_RUN_BINDING_INVALID");
        Objects.requireNonNull(accessibilityArtifactId, "accessibilityArtifactId");
        structuralCounts = Map.copyOf(structuralCounts == null ? Map.of() : structuralCounts);
        if (!"REQUIRES_HUMAN_REVIEW".equals(uxHeuristicsStatus))
            throw new IllegalArgumentException("J4_UX_HEURISTICS_STATUS_INVALID");
        candidates = List.copyOf(candidates == null ? List.of() : candidates);
        if (candidates.isEmpty()) throw new IllegalArgumentException("J4_AUDIT_CANDIDATES_EMPTY");
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}

record J4ReviewedFindingsArtifact(
        String schemaVersion,
        String deploymentRevision,
        String deploymentEvidenceHash,
        FindingPackage findings,
        VerifiedHumanReview review
) {
    J4ReviewedFindingsArtifact {
        if (!"j4-reviewed-findings-v2".equals(schemaVersion))
            throw new IllegalArgumentException("J4_REVIEWED_FINDINGS_SCHEMA_INVALID");
        new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
        Objects.requireNonNull(findings, "findings");
        Objects.requireNonNull(review, "review");
        if (!review.claim().packageId().equals(findings.packageId())
                || !review.claim().packageHash().equals(findings.packageHash())
                || !review.claim().runId().equals(findings.runId())
                || !review.claim().runHash().equals(findings.runHash())
                || !review.claim().scope().equals(findings.scope())) {
            throw new IllegalArgumentException("J4_REVIEWED_FINDINGS_BINDING_INVALID");
        }
    }

    J4DeploymentProofBinding proof() {
        return new J4DeploymentProofBinding(deploymentRevision, deploymentEvidenceHash);
    }
}
