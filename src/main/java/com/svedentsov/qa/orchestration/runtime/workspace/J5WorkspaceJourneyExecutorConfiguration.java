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
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.DurableSecuritySandboxGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityLaunchManifestRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityServerProfileCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.PostgresSecurityExecutionAttemptRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityAssessmentEvaluator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyTransitionPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecuritySafetyPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecuritySandboxExecutionPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityScenarioGenerator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecuritySourceVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.NO_HASH;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.OPENAPI_READ;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RBAC_EXTRACT;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.SECURITY_SANDBOX;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.SECURITY_TESTS;

/** Strict J5 workspace composition. No legacy free-map/LLM security agent is trusted here. */
@Configuration(proxyBeanMethods = false)
public class J5WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class,
        WorkspaceExecutionArtifactStore.class})
    J5WorkspaceArtifactSupport j5WorkspaceArtifactSupport(
        WorkspaceJourneyContextArtifactReader contextReader,
        WorkspaceExecutionArtifactStore artifactStore,
        ObjectMapper objectMapper
    ) {
        return new J5WorkspaceArtifactSupport(contextReader, artifactStore, objectMapper);
    }

    @Bean
    @ConditionalOnBean({J5WorkspaceArtifactSupport.class, SecuritySourceVerifier.class})
    WorkspaceJourneyCapabilityContracts.Executor j5SourceExecutor(
        J5WorkspaceArtifactSupport support,
        SecuritySourceVerifier verifier
    ) {
        return new J5SourceExecutor(support, verifier);
    }

    @Bean
    @ConditionalOnBean(J5WorkspaceArtifactSupport.class)
    WorkspaceJourneyCapabilityContracts.Executor j5RuleExecutor(
        J5WorkspaceArtifactSupport support
    ) {
        return new J5RuleExecutor(support);
    }

    @Bean
    @ConditionalOnBean({J5WorkspaceArtifactSupport.class, SecurityScenarioGenerator.class})
    WorkspaceJourneyCapabilityContracts.Executor j5TestCodeExecutor(
        J5WorkspaceArtifactSupport support,
        SecurityScenarioGenerator generator
    ) {
        return new J5TestCodeExecutor(support, generator);
    }

    @Bean
    @ConditionalOnBean({PostgresSecurityExecutionAttemptRepository.class,
        SecuritySandboxExecutionPort.class})
    @ConditionalOnMissingBean(com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecuritySandboxGateway.class)
    DurableSecuritySandboxGateway j5DurableSecuritySandboxGateway(
        PostgresSecurityExecutionAttemptRepository attempts,
        SecuritySandboxExecutionPort runner
    ) {
        return new DurableSecuritySandboxGateway(attempts, runner, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnBean({J5WorkspaceArtifactSupport.class,
        DurableSecuritySandboxGateway.class,
        SecurityJourneyRepository.class,
        SecuritySourceVerifier.class,
        SecurityScenarioGenerator.class,
        SecuritySafetyPolicy.class,
        SecurityExecutionReceiptVerifier.class,
        SecurityAssessmentEvaluator.class,
        SecurityJourneyTransitionPolicy.class,
        J5SecurityEnvironmentBoundary.class,
        J5SecurityDangerousApprovalBoundary.class,
        J5SecurityLaunchManifestRepository.class,
        J5SecurityServerProfileCatalog.class})
    WorkspaceJourneyCapabilityContracts.Executor j5SandboxExecutor(
        J5WorkspaceArtifactSupport support,
        DurableSecuritySandboxGateway sandbox,
        SecurityJourneyRepository repository,
        SecuritySourceVerifier sourceVerifier,
        SecurityScenarioGenerator scenarioGenerator,
        SecuritySafetyPolicy safetyPolicy,
        SecurityExecutionReceiptVerifier executionVerifier,
        SecurityAssessmentEvaluator assessmentEvaluator,
        SecurityJourneyTransitionPolicy transitions,
        J5SecurityEnvironmentBoundary environments,
        J5SecurityDangerousApprovalBoundary approvals,
        J5SecurityLaunchManifestRepository manifests,
        J5SecurityServerProfileCatalog profiles
    ) {
        SecurityJourneyService service = new SecurityJourneyService(
            sandbox, repository, sourceVerifier, scenarioGenerator, safetyPolicy,
            executionVerifier, assessmentEvaluator, transitions);
        return new J5SandboxExecutor(support, service, environments, approvals,
            manifests, profiles, executionVerifier, Clock.systemUTC());
    }
}

abstract class AbstractJ5Executor implements WorkspaceJourneyCapabilityContracts.Executor {
    final J5WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ5Executor(
        J5WorkspaceArtifactSupport support,
        RequiredCapability capability,
        String executorId
    ) {
        this.support = Objects.requireNonNull(support, "support");
        this.binding = new Binding(
            capability.id(), capability.version(), capability.type(), executorId);
    }

    @Override
    public final Binding binding() {
        return binding;
    }

    final Result result(Command command, String summary, Map<String, Object> artifacts) {
        if (!artifacts.keySet().equals(new LinkedHashSet<>(command.expectedArtifacts()))) {
            throw failed("J5_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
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

final class J5SourceExecutor extends AbstractJ5Executor {
    private final SecuritySourceVerifier verifier;

    J5SourceExecutor(J5WorkspaceArtifactSupport support, SecuritySourceVerifier verifier) {
        super(support, OPENAPI_READ, "j5-strict-context-source-v1");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.context(command, "OPENAPI_SNAPSHOT", J5OpenApiContext.class),
                support.context(command, "CODE_SNAPSHOT", J5CodeContext.class))
            .map(tuple -> {
                J5SourceArtifact artifact = source(command, tuple.getT1(), tuple.getT2());
                return result(command,
                    "Exact OpenAPI and code versions were reread from verified context artifacts.",
                    support.artifacts("j5.api-contract-snapshot", artifact));
            });
    }

    private J5SourceArtifact source(
        Command command,
        J5ContextValue<J5OpenApiContext> openApiContext,
        J5ContextValue<J5CodeContext> codeContext
    ) {
        J5OpenApiContext open = openApiContext.value();
        J5CodeContext code = codeContext.value();
        if (open.observedAt().isAfter(openApiContext.reference().verifiedAt())
            || code.observedAt().isAfter(codeContext.reference().verifiedAt())) {
            throw failed("J5_SOURCE_CONTEXT_TIME_INVALID");
        }
        DataScope scope = new DataScope(
            command.scope().tenantId(), command.scope().projectId().toString(),
            command.workspaceId());
        List<ApiEndpoint> endpoints = open.endpoints().stream()
            .map(this::endpoint).sorted(Comparator.comparing(ApiEndpoint::operationId)).toList();
        EvidenceRef openEvidence = support.evidence(
            openApiContext.reference(), scope, EvidenceKind.OPENAPI_SOURCE,
            open.documentHash(), EvidenceIntegrity.VERIFIED, "j8-openapi-context");
        OpenApiSnapshot openDraft = new OpenApiSnapshot(
            open.specificationId(), open.specificationVersion(), open.documentHash(), endpoints,
            List.of(openEvidence), open.observedAt(), NO_HASH);
        OpenApiSnapshot openSnapshot = new OpenApiSnapshot(
            openDraft.specificationId(), openDraft.version(), openDraft.documentHash(),
            openDraft.endpoints(), openDraft.evidence(), openDraft.observedAt(),
            SecurityJourneyHashing.openApiSnapshotHash(openDraft));

        EvidenceRef codeEvidence = support.evidence(
            codeContext.reference(), scope, EvidenceKind.CODE_SOURCE,
            code.treeHash(), EvidenceIntegrity.VERIFIED, "j8-code-context");
        List<CodeFile> files = code.files().stream()
            .sorted(Comparator.comparing(CodeFile::path)).toList();
        CodeSnapshot codeDraft = new CodeSnapshot(
            code.repositoryId(), code.commitHash(), code.treeHash(), files,
            List.of(codeEvidence), code.observedAt(), NO_HASH);
        CodeSnapshot codeSnapshot = new CodeSnapshot(
            codeDraft.repositoryId(), codeDraft.commitHash(), codeDraft.treeHash(),
            codeDraft.files(), codeDraft.evidence(), codeDraft.observedAt(),
            SecurityJourneyHashing.codeSnapshotHash(codeDraft));

        Instant fetchedAt = latest(
            openApiContext.reference().verifiedAt(), codeContext.reference().verifiedAt());
        AuthoritativeSourceBundle bundleDraft = new AuthoritativeSourceBundle(
            scope, openSnapshot, codeSnapshot, fetchedAt, NO_HASH);
        AuthoritativeSourceBundle bundle = new AuthoritativeSourceBundle(
            bundleDraft.scope(), bundleDraft.openApi(), bundleDraft.code(),
            bundleDraft.fetchedAt(), SecurityJourneyHashing.sourceBundleHash(bundleDraft));
        SourceRequest request = new SourceRequest(
            scope, openSnapshot.specificationId(), openSnapshot.version(),
            openSnapshot.documentHash(), codeSnapshot.repositoryId(), codeSnapshot.commitHash(),
            codeSnapshot.treeHash(), latest(openSnapshot.observedAt(), codeSnapshot.observedAt()));
        verifier.verify(request, bundle);
        SecurityJourneyIntegrity.requireSourceBundle(scope, bundle);
        return new J5SourceArtifact(
            "j5-source-artifact-v1", request, bundle,
            openApiContext.reference().contentHash(), codeContext.reference().contentHash());
    }

    private ApiEndpoint endpoint(J5OpenApiEndpointContext context) {
        ApiEndpoint draft = new ApiEndpoint(
            context.operationId(), context.pathTemplate(), context.method(), context.sensitivity(),
            context.requestSchemaHash(), context.responseSchemaHash(), context.pathParameters(),
            context.resourceIdentifierParameters(), NO_HASH);
        return new ApiEndpoint(
            draft.operationId(), draft.pathTemplate(), draft.method(), draft.sensitivity(),
            draft.requestSchemaHash(), draft.responseSchemaHash(), draft.pathParameters(),
            draft.resourceIdentifierParameters(), SecurityJourneyHashing.endpointHash(draft));
    }

    private Instant latest(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }
}

final class J5RuleExecutor extends AbstractJ5Executor {

    J5RuleExecutor(J5WorkspaceArtifactSupport support) {
        super(support, RBAC_EXTRACT, "j5-strict-access-policy-model-v1");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j5.api-contract-snapshot", J5SourceArtifact.class),
                support.context(command, "ACCESS_POLICY", J5AccessPolicyContext.class))
            .map(tuple -> {
                J5SourceArtifact source = tuple.getT1();
                J5ContextValue<J5AccessPolicyContext> context = tuple.getT2();
                AccessRuleModel model = model(source, context);
                String summary = model.status() == ModelStatus.READY
                    ? "Access rules were normalized with an exact confirmed/hypothesis boundary."
                    : "Access rules are NOT_EVALUATED: " + model.reasonCode();
                return result(command, summary,
                    support.artifacts("j5.authorization-rules", new J5RuleArtifact(
                        "j5-rule-artifact-v1", source, model,
                        context.reference().contentHash())));
            });
    }

    private AccessRuleModel model(
        J5SourceArtifact source,
        J5ContextValue<J5AccessPolicyContext> context
    ) {
        J5AccessPolicyContext policy = context.value();
        AuthoritativeSourceBundle sources = source.sources();
        if (!policy.openApiDocumentHash().equals(sources.openApi().documentHash())
            || !policy.codeTreeHash().equals(sources.code().treeHash())
            || policy.observedAt().isAfter(context.reference().verifiedAt())) {
            throw failed("J5_ACCESS_POLICY_SOURCE_BINDING_INVALID");
        }
        Set<String> operations = sources.openApi().endpoints().stream()
            .map(ApiEndpoint::operationId).collect(Collectors.toCollection(LinkedHashSet::new));
        List<AccessRule> rules = policy.rules().stream()
            .map(rule -> rule(source.sources(), context.reference(), rule))
            .sorted(Comparator.comparing(AccessRule::ruleId)).toList();
        Set<String> ruled = rules.stream().map(AccessRule::operationId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> unknown = new LinkedHashSet<>(policy.unknownOperationIds());
        Set<String> denominator = new LinkedHashSet<>(ruled);
        denominator.addAll(unknown);
        if (!operations.equals(denominator) || !java.util.Collections.disjoint(ruled, unknown)) {
            throw failed("J5_ACCESS_POLICY_OPERATION_DENOMINATOR_INVALID");
        }
        Instant createdAt = latest(sources.fetchedAt(), context.reference().verifiedAt());
        ModelStatus status = rules.isEmpty() ? ModelStatus.NOT_EVALUATED : ModelStatus.READY;
        String reason = rules.isEmpty() ? "ACCESS_POLICY_RULES_EMPTY" : "READY";
        AccessRuleModel draft = new AccessRuleModel(
            sources.bundleHash(), status, reason, rules,
            unknown.stream().sorted().toList(), createdAt, NO_HASH);
        AccessRuleModel model = new AccessRuleModel(
            draft.sourceBundleHash(), draft.status(), draft.reasonCode(), draft.rules(),
            draft.unknownOperationIds(), draft.createdAt(),
            SecurityJourneyHashing.ruleModelHash(draft));
        SecurityJourneyIntegrity.requireRuleModel(sources.scope(), sources, model);
        return model;
    }

    private AccessRule rule(
        AuthoritativeSourceBundle sources,
        ContextReference reference,
        J5PolicyRuleContext context
    ) {
        DataScope scope = sources.scope();
        EvidenceIntegrity integrity = context.evidenceKind() == EvidenceKind.RULE_INFERENCE
            ? EvidenceIntegrity.UNVERIFIED : EvidenceIntegrity.VERIFIED;
        if ((context.certainty() == RuleCertainty.CONFIRMED
                && context.evidenceKind() == EvidenceKind.RULE_INFERENCE)
            || (context.certainty() == RuleCertainty.HYPOTHESIS
                && context.evidenceKind() != EvidenceKind.RULE_INFERENCE)
            || !EnumSet.of(EvidenceKind.CODE_RULE, EvidenceKind.POLICY_RULE,
                EvidenceKind.RULE_INFERENCE).contains(context.evidenceKind())) {
            throw failed("J5_ACCESS_RULE_CERTAINTY_EVIDENCE_INVALID");
        }
        if (context.evidenceKind() == EvidenceKind.CODE_RULE
            && !context.evidenceContentHash().equals(sources.code().treeHash())) {
            throw failed("J5_CODE_RULE_EVIDENCE_BINDING_INVALID");
        }
        EvidenceRef evidence = new EvidenceRef(
            support.stableUuid(reference.evidenceId(), context.ruleId(), "rule-evidence"),
            scope.scopeHash(), context.evidenceKind(), context.evidenceContentHash(), integrity,
            "j8-access-policy-context", context.ruleId(), reference.verifiedAt());
        AccessRule draft = new AccessRule(
            context.ruleId(), context.operationId(), context.effect(), context.principal(),
            context.resourceBoundary(), context.certainty(), context.criticality(),
            List.of(evidence), NO_HASH);
        return new AccessRule(
            draft.ruleId(), draft.operationId(), draft.effect(), draft.principal(),
            draft.resourceBoundary(), draft.certainty(), draft.criticality(), draft.evidence(),
            SecurityJourneyHashing.ruleHash(draft));
    }

    private Instant latest(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }
}

final class J5TestCodeExecutor extends AbstractJ5Executor {
    private final SecurityScenarioGenerator generator;

    J5TestCodeExecutor(
        J5WorkspaceArtifactSupport support,
        SecurityScenarioGenerator generator
    ) {
        super(support, SECURITY_TESTS, "j5-deterministic-security-cases-v1");
        this.generator = Objects.requireNonNull(generator, "generator");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j5.authorization-rules", J5RuleArtifact.class)
            .map(ruleArtifact -> {
                AuthoritativeSourceBundle sources = ruleArtifact.source().sources();
                AccessRuleModel model = ruleArtifact.model();
                SecurityJourneyIntegrity.requireRuleModel(sources.scope(), sources, model);
                SecurityTestPlan plan = generator.generate(sources, model);
                if (plan.status() == PlanStatus.NOT_EVALUATED) {
                    return result(command,
                        "Security test generation is NOT_EVALUATED: " + plan.reasonCode(),
                        support.artifacts("j5.security-test-model", new J5TestArtifact(
                            "j5-test-artifact-v1", ruleArtifact, plan,
                            Optional.empty(), List.of())));
                }
                List<J5GeneratedSecurityCase> cases = generatedCases(sources, plan);
                String codeArtifactHash = support.hash(cases);
                String changeSetHash = SecurityJourneyHashing.derivedHash(
                    "workspace-generated-security-tests",
                    List.of(sources.bundleHash(), plan.planHash(), codeArtifactHash));
                Instant createdAt = plan.createdAt();
                EvidenceRef evidence = new EvidenceRef(
                    support.stableUuid(command.runId(), command.stepId(), "generated-tests"),
                    sources.scope().scopeHash(), EvidenceKind.GENERATED_TEST,
                    codeArtifactHash, EvidenceIntegrity.VERIFIED,
                    "j5-deterministic-security-case-generator", plan.planHash(), createdAt);
                GeneratedTestBundle draft = new GeneratedTestBundle(
                    sources.scope().scopeHash(), sources.bundleHash(), plan.planHash(),
                    "j5-deterministic-security-cases-v1", codeArtifactHash, changeSetHash,
                    plan.scenarios().stream().map(SecurityScenario::scenarioHash).sorted().toList(),
                    List.of(evidence), createdAt, NO_HASH);
                GeneratedTestBundle generated = new GeneratedTestBundle(
                    draft.scopeHash(), draft.sourceBundleHash(), draft.planHash(),
                    draft.generatorVersion(), draft.codeArtifactHash(), draft.changeSetHash(),
                    draft.scenarioHashes(), draft.evidence(), draft.createdAt(),
                    SecurityJourneyHashing.generatedTestBundleHash(draft));
                SecurityJourneyIntegrity.requireGeneratedTests(
                    sources.scope(), sources, plan, generated);
                return result(command,
                    "The exact negative, contract and IDOR case set was materialized.",
                    support.artifacts("j5.security-test-model", new J5TestArtifact(
                        "j5-test-artifact-v1", ruleArtifact, plan,
                        Optional.of(generated), cases)));
            });
    }

    private List<J5GeneratedSecurityCase> generatedCases(
        AuthoritativeSourceBundle sources,
        SecurityTestPlan plan
    ) {
        Map<String, ApiEndpoint> endpoints = sources.openApi().endpoints().stream()
            .collect(Collectors.toMap(ApiEndpoint::operationId, item -> item));
        return plan.scenarios().stream().map(scenario -> {
            ApiEndpoint endpoint = Optional.ofNullable(endpoints.get(scenario.operationId()))
                .orElseThrow(() -> failed("J5_GENERATED_CASE_ENDPOINT_MISSING"));
            return new J5GeneratedSecurityCase(
                scenario.scenarioId(), scenario.scenarioHash(), endpoint.operationId(),
                endpoint.pathTemplate(), endpoint.method(), scenario.kind(), scenario.basis(),
                scenario.risk(), scenario.expectedOutcome(), scenario.personaArtifactHash(),
                scenario.targetResourceArtifactHash());
        }).sorted(Comparator.comparing(J5GeneratedSecurityCase::scenarioId)).toList();
    }
}

final class J5SandboxExecutor extends AbstractJ5Executor {
    private final SecurityJourneyService service;
    private final J5SecurityEnvironmentBoundary environments;
    private final J5SecurityDangerousApprovalBoundary approvals;
    private final J5SecurityLaunchManifestRepository manifests;
    private final J5SecurityServerProfileCatalog profiles;
    private final SecurityExecutionReceiptVerifier executionVerifier;
    private final Clock clock;

    J5SandboxExecutor(
        J5WorkspaceArtifactSupport support,
        SecurityJourneyService service,
        J5SecurityEnvironmentBoundary environments,
        J5SecurityDangerousApprovalBoundary approvals,
        J5SecurityLaunchManifestRepository manifests,
        J5SecurityServerProfileCatalog profiles,
        SecurityExecutionReceiptVerifier executionVerifier,
        Clock clock
    ) {
        super(support, SECURITY_SANDBOX, "j5-durable-approved-isolated-sandbox-v1");
        this.service = Objects.requireNonNull(service, "service");
        this.environments = Objects.requireNonNull(environments, "environments");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
        this.manifests = Objects.requireNonNull(manifests, "manifests");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.executionVerifier = Objects.requireNonNull(executionVerifier, "executionVerifier");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j5.security-test-model", J5TestArtifact.class),
                support.contextHash(command, "ALLOWED_ENVIRONMENT"))
            .flatMap(tuple -> prepare(command, tuple.getT1(), tuple.getT2())
                .flatMap(planned -> approveIfRequired(command, planned))
                .flatMap(current -> registerAndExecute(command, current)))
            .map(executed -> {
                VerifiedSecurityExecutionReceipt receipt = executed.executionReceipt()
                    .orElseThrow(() -> failed("J5_VERIFIED_SANDBOX_RECEIPT_MISSING"));
                SecurityAssessment assessment = executed.assessment()
                    .orElseThrow(() -> failed("J5_SECURITY_ASSESSMENT_MISSING"));
                if (assessment.status() == AssessmentStatus.NOT_EVALUATED) {
                    throw notEvaluated("J5_SECURITY_" + assessment.reasonCode());
                }
                String summary = "The isolated run was officially reread; assessment is "
                    + assessment.status() + ": " + assessment.reasonCode();
                return result(command, summary, support.artifacts(
                    "j5.security-sandbox-receipt", new J5SandboxReceiptArtifact(
                        "j5-sandbox-receipt-v1", executed, receipt),
                    "j5.security-findings", new J5FindingsArtifact(
                        "j5-security-findings-v1", assessment)));
            });
    }

    private Mono<SecurityJourneySnapshot> prepare(
        Command command,
        J5TestArtifact artifact,
        String environmentArtifactHash
    ) {
        if (artifact.plan().status() != PlanStatus.READY
            || artifact.generated().isEmpty()) {
            return Mono.error(notEvaluated(artifact.plan().reasonCode()));
        }
        J5SourceArtifact source = artifact.rules().source();
        J5SecurityEnvironmentBoundary.ResolutionCommand resolution =
            new J5SecurityEnvironmentBoundary.ResolutionCommand(
                command, source.sources().scope(), artifact.plan(), environmentArtifactHash);
        Mono<SecurityEnvironment> resolved = environments.resolve(resolution);
        if (resolved == null) {
            return Mono.error(failed("J5_SECURITY_ENVIRONMENT_BOUNDARY_INVALID"));
        }
        return resolved.switchIfEmpty(Mono.error(failed(
                "J5_ALLOWED_SECURITY_ENVIRONMENT_MISSING")))
            .flatMap(environment -> {
                UUID journeyId = support.stableUuid(
                    command.workspaceId(), command.runId(), "j5-journey");
                PrepareCommand prepare = new PrepareCommand(
                    journeyId, source.request(), environment,
                    "j5-prepare-" + command.stepId(), artifact.generated().orElseThrow().createdAt());
                return service.prepareVerified(
                    prepare, source.sources(), artifact.rules().model(), artifact.plan(),
                    artifact.generated());
            });
    }

    private Mono<SecurityJourneySnapshot> approveIfRequired(
        Command command,
        SecurityJourneySnapshot planned
    ) {
        if (planned.plan().dangerousScenarioIds().isEmpty()) {
            return Mono.just(planned);
        }
        Mono<J5SecurityDangerousApprovalBoundary.ApprovalClaim> authorization =
            approvals.authorize(new J5SecurityDangerousApprovalBoundary.ApprovalCommand(
                command, planned));
        if (authorization == null) {
            return Mono.error(failed("J5_DANGEROUS_APPROVAL_BOUNDARY_INVALID"));
        }
        return authorization
            .switchIfEmpty(Mono.error(failed("J5_DANGEROUS_ACTION_APPROVAL_MISSING")))
            .flatMap(claim -> service.approveDangerousActions(
                new ApproveDangerousActionsCommand(
                    planned, claim.approvalId(), claim.actorId(), claim.decision(),
                    claim.evidence(), claim.idempotencyKey(), claim.decidedAt())))
            .flatMap(approved -> approved.stage() == JourneyStage.DANGEROUS_ACTIONS_APPROVED
                ? Mono.just(approved)
                : Mono.error(notEvaluated("J5_DANGEROUS_ACTIONS_REJECTED")));
    }

    private Mono<SecurityJourneySnapshot> execute(
        Command command,
        SecurityJourneySnapshot current
    ) {
        Instant requestedAt = current.createdAt();
        return service.execute(new ExecuteCommand(
            current,
            support.stableUuid(command.runId(), command.stepId(), "sandbox-request"),
            support.stableUuid(command.runId(), command.stepId(), "sandbox-receipt"),
            "j5-execute-" + command.stepId(), requestedAt));
    }

    private Mono<SecurityJourneySnapshot> registerAndExecute(
        Command command,
        SecurityJourneySnapshot current
    ) {
        ParentArtifactReference parent = support.parentReference(
            command, "j5.security-test-model");
        J5SecurityServerProfileCatalog.ResolvedProfile profile =
            profiles.exactStored(current.environment(), current.plan(), clock.instant());
        UUID requestId = support.stableUuid(
            command.runId(), command.stepId(), "sandbox-request");
        String idempotencyKey = "j5-execute-" + command.stepId();
        SecurityExecutionRequest expected = executionVerifier.request(
            current, requestId, idempotencyKey, current.createdAt());
        J5SecurityServerProfileCatalog.RunnerIdentity runner = profiles.runnerIdentity();
        UUID manifestId = support.stableUuid(
            command.runId(), command.stepId(), "sandbox-launch-manifest");
        var registration = new J5SecurityLaunchManifestRepository.Registration(
            manifestId, command.workspaceId(), command.runId(), command.stepId(),
            parent.artifactId(), parent.contentHash(), command.parentArtifacts().setHash(),
            current, expected.binding(), expected.orderedScenarioIds(),
            runner.originHash(), runner.provider(), runner.project(),
            profile.runnerEnvironmentProfileId(), profile.fixtureProfileId(),
            profile.sourceProfileId(), current.createdAt());
        return manifests.register(registration)
            .flatMap(stored -> stored.binding().equals(expected.binding())
                && stored.orderedScenarioIds().equals(expected.orderedScenarioIds())
                ? execute(command, current)
                : Mono.error(failed("J5_LAUNCH_MANIFEST_BINDING_MISMATCH")));
    }
}

final class J5WorkspaceArtifactSupport {
    private static final Set<String> OUTER_FIELDS = Set.of(
        "schemaVersion", "artifactType", "summary", "value");

    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper mapper;

    J5WorkspaceArtifactSupport(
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

    <T> Mono<J5ContextValue<T>> context(Command command, String kind, Class<T> type) {
        ContextReference reference = exactContextReference(command, kind);
        return contextReader.read(command, reference).map(validated -> {
            try {
                T value = mapper.treeToValue(validated.payload(), type);
                return new J5ContextValue<>(reference, value);
            } catch (Exception error) {
                SecurityException rejected = new SecurityException(
                    "J5_CONTEXT_PAYLOAD_INVALID:" + kind);
                rejected.initCause(error);
                throw rejected;
            }
        });
    }

    Mono<String> contextHash(Command command, String kind) {
        ContextReference reference = exactContextReference(command, kind);
        return contextReader.read(command, reference).map(ignored -> reference.contentHash());
    }

    private ContextReference exactContextReference(Command command, String kind) {
        List<ContextReference> references = command.authority()
            .orElseThrow(() -> new SecurityException("J5_CONTEXT_AUTHORITY_MISSING"))
            .contextReferences().stream().filter(reference -> kind.equals(reference.kind()))
            .toList();
        if (references.size() != 1) {
            throw new SecurityException("J5_CONTEXT_REFERENCE_NOT_EXACT:" + kind);
        }
        return references.getFirst();
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        ParentArtifactReference reference;
        try {
            reference = parentReference(command, artifactType);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return artifactStore.find(reference.artifactId())
            .switchIfEmpty(Mono.error(new SecurityException("J5_PARENT_ARTIFACT_MISSING")))
            .map(stored -> {
                WorkspaceJourneyParentArtifactProvenance.requireExact(
                    command, reference, stored,
                    "J5_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                return decodeParent(stored.payloadJson(), artifactType, type);
            });
    }

    ParentArtifactReference parentReference(Command command, String artifactType) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
            .filter(reference -> artifactType.equals(reference.artifactType())).toList();
        if (references.size() != 1) {
            throw new SecurityException("J5_PARENT_ARTIFACT_NOT_EXACT:" + artifactType);
        }
        return references.getFirst();
    }

    private <T> T decodeParent(String json, String artifactType, Class<T> type) {
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                || !"workspace-step-artifact-v1".equals(root.path("schemaVersion").asText())
                || !artifactType.equals(root.path("artifactType").asText())
                || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                || !root.path("value").isObject()) {
                throw new SecurityException("J5_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return mapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException(
                "J5_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    EvidenceRef evidence(
        ContextReference reference,
        DataScope scope,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        String source
    ) {
        return new EvidenceRef(
            reference.evidenceId(), scope.scopeHash(), kind, contentHash, integrity,
            source, reference.artifactId().toString(), reference.verifiedAt());
    }

    Map<String, Object> artifacts(Object... pairs) {
        if (pairs == null || pairs.length == 0 || pairs.length % 2 != 0) {
            throw new IllegalArgumentException("J5_ARTIFACT_PAIRS_INVALID");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            String key = Objects.toString(pairs[index], "");
            @SuppressWarnings("unchecked")
            Map<String, Object> value = mapper.convertValue(
                Objects.requireNonNull(pairs[index + 1], "artifact value"),
                LinkedHashMap.class);
            if (result.put(key, value) != null) {
                throw new IllegalArgumentException("J5_ARTIFACT_DUPLICATED");
            }
        }
        return Map.copyOf(result);
    }

    String hash(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(mapper.writeValueAsBytes(value)));
        } catch (Exception error) {
            throw new IllegalArgumentException("J5_EVIDENCE_ENCODING_FAILED", error);
        }
    }

    UUID stableUuid(Object... coordinates) {
        String canonical = "j5-deterministic-id-v1\n" + java.util.Arrays.stream(coordinates)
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
}

record J5ContextValue<T>(ContextReference reference, T value) {
    J5ContextValue {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(value, "value");
    }
}

record J5OpenApiContext(
    String schemaVersion,
    String specificationId,
    String specificationVersion,
    String documentHash,
    List<J5OpenApiEndpointContext> endpoints,
    Instant observedAt
) {
    J5OpenApiContext {
        exactSchema(schemaVersion, "qa-context-openapi-snapshot-v1",
            "J5_OPENAPI_CONTEXT_SCHEMA_INVALID");
        endpoints = List.copyOf(endpoints == null ? List.of() : endpoints);
        if (endpoints.isEmpty() || endpoints.size() > 20_000
            || endpoints.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("J5_OPENAPI_CONTEXT_ENDPOINTS_INVALID");
        }
        Objects.requireNonNull(observedAt, "observedAt");
    }

    private static void exactSchema(String actual, String expected, String code) {
        if (!expected.equals(actual)) throw new IllegalArgumentException(code);
    }
}

record J5OpenApiEndpointContext(
    String operationId,
    String pathTemplate,
    HttpMethod method,
    EndpointSensitivity sensitivity,
    String requestSchemaHash,
    String responseSchemaHash,
    List<String> pathParameters,
    List<String> resourceIdentifierParameters
) {
    J5OpenApiEndpointContext {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(sensitivity, "sensitivity");
        pathParameters = List.copyOf(pathParameters == null ? List.of() : pathParameters);
        resourceIdentifierParameters = List.copyOf(
            resourceIdentifierParameters == null ? List.of() : resourceIdentifierParameters);
    }
}

record J5CodeContext(
    String schemaVersion,
    String repositoryId,
    String commitHash,
    String treeHash,
    List<CodeFile> files,
    Instant observedAt
) {
    J5CodeContext {
        if (!"qa-context-code-snapshot-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_CODE_CONTEXT_SCHEMA_INVALID");
        }
        files = List.copyOf(files == null ? List.of() : files);
        if (files.isEmpty() || files.size() > 50_000 || files.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("J5_CODE_CONTEXT_FILES_INVALID");
        }
        Objects.requireNonNull(observedAt, "observedAt");
    }
}

record J5AccessPolicyContext(
    String schemaVersion,
    String openApiDocumentHash,
    String codeTreeHash,
    List<J5PolicyRuleContext> rules,
    List<String> unknownOperationIds,
    Instant observedAt
) {
    J5AccessPolicyContext {
        if (!"qa-context-access-policy-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_ACCESS_POLICY_CONTEXT_SCHEMA_INVALID");
        }
        rules = List.copyOf(rules == null ? List.of() : rules);
        unknownOperationIds = List.copyOf(
            unknownOperationIds == null ? List.of() : unknownOperationIds);
        if (rules.size() > 50_000 || rules.stream().anyMatch(Objects::isNull)
            || unknownOperationIds.size() > 20_000
            || rules.stream().map(J5PolicyRuleContext::ruleId).distinct().count() != rules.size()
            || unknownOperationIds.stream().distinct().count() != unknownOperationIds.size()) {
            throw new IllegalArgumentException("J5_ACCESS_POLICY_CONTEXT_CONTENT_INVALID");
        }
        Objects.requireNonNull(observedAt, "observedAt");
    }
}

record J5PolicyRuleContext(
    String ruleId,
    String operationId,
    RuleEffect effect,
    String principal,
    ResourceBoundary resourceBoundary,
    RuleCertainty certainty,
    Criticality criticality,
    EvidenceKind evidenceKind,
    String evidenceContentHash
) {
    J5PolicyRuleContext {
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(resourceBoundary, "resourceBoundary");
        Objects.requireNonNull(certainty, "certainty");
        Objects.requireNonNull(criticality, "criticality");
        Objects.requireNonNull(evidenceKind, "evidenceKind");
        if (evidenceContentHash == null || !evidenceContentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J5_ACCESS_RULE_EVIDENCE_HASH_INVALID");
        }
    }
}

record J5SourceArtifact(
    String schemaVersion,
    SourceRequest request,
    AuthoritativeSourceBundle sources,
    String openApiContextHash,
    String codeContextHash
) {
    J5SourceArtifact {
        if (!"j5-source-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_SOURCE_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(sources, "sources");
        requireHash(openApiContextHash, "J5_OPENAPI_CONTEXT_HASH_INVALID");
        requireHash(codeContextHash, "J5_CODE_CONTEXT_HASH_INVALID");
        if (!request.scope().equals(sources.scope())) {
            throw new IllegalArgumentException("J5_SOURCE_ARTIFACT_SCOPE_INVALID");
        }
    }

    private static void requireHash(String value, String code) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(code);
        }
    }
}

record J5RuleArtifact(
    String schemaVersion,
    J5SourceArtifact source,
    AccessRuleModel model,
    String accessPolicyContextHash
) {
    J5RuleArtifact {
        if (!"j5-rule-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_RULE_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(model, "model");
        if (accessPolicyContextHash == null
            || !accessPolicyContextHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J5_ACCESS_POLICY_CONTEXT_HASH_INVALID");
        }
    }
}

record J5GeneratedSecurityCase(
    String scenarioId,
    String scenarioHash,
    String operationId,
    String pathTemplate,
    HttpMethod method,
    ScenarioKind kind,
    ScenarioBasis basis,
    ActionRisk risk,
    ExpectedOutcome expectedOutcome,
    String personaArtifactHash,
    String targetResourceArtifactHash
) {
    J5GeneratedSecurityCase {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(basis, "basis");
        Objects.requireNonNull(risk, "risk");
        Objects.requireNonNull(expectedOutcome, "expectedOutcome");
    }
}

record J5TestArtifact(
    String schemaVersion,
    J5RuleArtifact rules,
    SecurityTestPlan plan,
    Optional<GeneratedTestBundle> generated,
    List<J5GeneratedSecurityCase> cases
) {
    J5TestArtifact {
        if (!"j5-test-artifact-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_TEST_ARTIFACT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(plan, "plan");
        generated = generated == null ? Optional.empty() : generated;
        cases = List.copyOf(cases == null ? List.of() : cases);
        if ((plan.status() == PlanStatus.READY)
            != (generated.isPresent() && !cases.isEmpty())) {
            throw new IllegalArgumentException("J5_TEST_ARTIFACT_SHAPE_INVALID");
        }
    }
}

record J5SandboxReceiptArtifact(
    String schemaVersion,
    SecurityJourneySnapshot snapshot,
    VerifiedSecurityExecutionReceipt receipt
) {
    J5SandboxReceiptArtifact {
        if (!"j5-sandbox-receipt-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_SANDBOX_RECEIPT_SCHEMA_INVALID");
        }
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(receipt, "receipt");
        if (!snapshot.executionReceipt().filter(receipt::equals).isPresent()) {
            throw new IllegalArgumentException("J5_SANDBOX_RECEIPT_BINDING_INVALID");
        }
    }
}

record J5FindingsArtifact(String schemaVersion, SecurityAssessment assessment) {
    J5FindingsArtifact {
        if (!"j5-security-findings-v1".equals(schemaVersion)) {
            throw new IllegalArgumentException("J5_FINDINGS_SCHEMA_INVALID");
        }
        Objects.requireNonNull(assessment, "assessment");
    }
}
