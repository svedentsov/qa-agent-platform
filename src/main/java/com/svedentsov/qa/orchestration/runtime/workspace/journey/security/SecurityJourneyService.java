package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Сквозной J5; создаётся только в точке композиции с реальными адаптерами. */
public final class SecurityJourneyService {

    private final SecuritySourcePort sourcePort;
    private final AccessRuleModelPort ruleModelPort;
    private final SecurityTestCodePort testCodePort;
    private final SecuritySandboxGateway sandboxGateway;
    private final SecurityJourneyRepository repository;
    private final SecuritySourceVerifier sourceVerifier;
    private final SecurityScenarioGenerator scenarioGenerator;
    private final SecuritySafetyPolicy safetyPolicy;
    private final SecurityExecutionReceiptVerifier executionVerifier;
    private final SecurityAssessmentEvaluator assessmentEvaluator;
    private final SecurityJourneyTransitionPolicy transitions;

    public SecurityJourneyService(
        SecuritySourcePort sourcePort,
        AccessRuleModelPort ruleModelPort,
        SecurityTestCodePort testCodePort,
        SecuritySandboxGateway sandboxGateway,
        SecurityJourneyRepository repository,
        SecuritySourceVerifier sourceVerifier,
        SecurityScenarioGenerator scenarioGenerator,
        SecuritySafetyPolicy safetyPolicy,
        SecurityExecutionReceiptVerifier executionVerifier,
        SecurityAssessmentEvaluator assessmentEvaluator,
        SecurityJourneyTransitionPolicy transitions
    ) {
        this.sourcePort = Objects.requireNonNull(sourcePort, "sourcePort");
        this.ruleModelPort = Objects.requireNonNull(ruleModelPort, "ruleModelPort");
        this.testCodePort = Objects.requireNonNull(testCodePort, "testCodePort");
        this.sandboxGateway = Objects.requireNonNull(sandboxGateway, "sandboxGateway");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.sourceVerifier = Objects.requireNonNull(sourceVerifier, "sourceVerifier");
        this.scenarioGenerator = Objects.requireNonNull(scenarioGenerator, "scenarioGenerator");
        this.safetyPolicy = Objects.requireNonNull(safetyPolicy, "safetyPolicy");
        this.executionVerifier = Objects.requireNonNull(executionVerifier, "executionVerifier");
        this.assessmentEvaluator = Objects.requireNonNull(assessmentEvaluator, "assessmentEvaluator");
        this.transitions = Objects.requireNonNull(transitions, "transitions");
    }

    /**
     * Execution-only composition used after the workspace route has already produced and
     * re-read the exact typed source, rule and generated-test artifacts.
     */
    public SecurityJourneyService(
        SecuritySandboxGateway sandboxGateway,
        SecurityJourneyRepository repository,
        SecuritySourceVerifier sourceVerifier,
        SecurityScenarioGenerator scenarioGenerator,
        SecuritySafetyPolicy safetyPolicy,
        SecurityExecutionReceiptVerifier executionVerifier,
        SecurityAssessmentEvaluator assessmentEvaluator,
        SecurityJourneyTransitionPolicy transitions
    ) {
        this(
            request -> Mono.error(new IllegalStateException(
                "J5_TRUSTED_SECURITY_SOURCE_GATEWAY_MISSING")),
            (scope, sources) -> Mono.error(new IllegalStateException(
                "J5_ACCESS_RULE_MODEL_ADAPTER_MISSING")),
            (scope, sources, plan) -> Mono.error(new IllegalStateException(
                "J5_SECURITY_TEST_CODE_ADAPTER_MISSING")),
            sandboxGateway, repository, sourceVerifier, scenarioGenerator, safetyPolicy,
            executionVerifier, assessmentEvaluator, transitions
        );
    }

    public Mono<SecurityJourneySnapshot> prepare(PrepareCommand command) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        DataScope scope = value.sourceRequest().scope();
        if (!value.environment().scopeHash().equals(scope.scopeHash())) {
            return Mono.error(new SecurityException("SECURITY_ENVIRONMENT_SCOPE_MISMATCH"));
        }
        if (value.requestedAt().isBefore(value.sourceRequest().requestedAt())) {
            return Mono.error(new IllegalArgumentException("J5_PREPARE_TIME_INVALID"));
        }
        return sourcePort.fetch(value.sourceRequest())
            .switchIfEmpty(Mono.error(new IllegalStateException("SECURITY_SOURCE_BUNDLE_MISSING")))
            .map(bundle -> sourceVerifier.verify(value.sourceRequest(), bundle))
            .flatMap(sources -> ruleModelPort.analyze(scope, sources)
                .switchIfEmpty(Mono.error(new IllegalStateException("SECURITY_RULE_MODEL_MISSING")))
                .map(model -> {
                    SecurityJourneyIntegrity.requireRuleModel(scope, sources, model);
                    SecurityTestPlan plan = scenarioGenerator.generate(sources, model);
                    safetyPolicy.requireEnvironment(scope, value.environment(), plan, value.requestedAt());
                    return new Prepared(sources, model, plan);
                }))
            .flatMap(prepared -> prepared.plan().status() == PlanStatus.NOT_EVALUATED
                ? Mono.just(initialSnapshot(value, prepared, Optional.empty(), prepared.plan().createdAt()))
                : testCodePort.generate(scope, prepared.sources(), prepared.plan())
                    .switchIfEmpty(Mono.error(new IllegalStateException("GENERATED_SECURITY_TESTS_MISSING")))
                    .map(generated -> {
                        SecurityJourneyIntegrity.requireGeneratedTests(
                            scope, prepared.sources(), prepared.plan(), generated
                        );
                        return initialSnapshot(
                            value, prepared, Optional.of(generated), generated.createdAt()
                        );
                    }))
            .flatMap(this::appendExact);
    }

    /**
     * Persists a planned snapshot from exact, independently re-read workspace artifacts.
     * It never calls a model or a free-form agent and recomputes every derivation itself.
     */
    public Mono<SecurityJourneySnapshot> prepareVerified(
        PrepareCommand command,
        AuthoritativeSourceBundle sources,
        AccessRuleModel ruleModel,
        SecurityTestPlan plan,
        Optional<GeneratedTestBundle> generatedTests
    ) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        AuthoritativeSourceBundle exactSources = sourceVerifier.verify(
            value.sourceRequest(), Objects.requireNonNull(sources, "sources"));
        AccessRuleModel exactModel = Objects.requireNonNull(ruleModel, "ruleModel");
        SecurityTestPlan exactPlan = Objects.requireNonNull(plan, "plan");
        Optional<GeneratedTestBundle> exactGenerated = generatedTests == null
            ? Optional.empty() : generatedTests;
        DataScope scope = value.sourceRequest().scope();
        if (!value.environment().scopeHash().equals(scope.scopeHash())) {
            return Mono.error(new SecurityException("SECURITY_ENVIRONMENT_SCOPE_MISMATCH"));
        }
        SecurityJourneyIntegrity.requireRuleModel(scope, exactSources, exactModel);
        SecurityTestPlan recomputedPlan = scenarioGenerator.generate(exactSources, exactModel);
        if (!recomputedPlan.equals(exactPlan)) {
            return Mono.error(new SecurityException("J5_SECURITY_PLAN_REPLAY_MISMATCH"));
        }
        if ((exactPlan.status() == PlanStatus.READY) != exactGenerated.isPresent()) {
            return Mono.error(new SecurityException("J5_GENERATED_TEST_SHAPE_INVALID"));
        }
        exactGenerated.ifPresent(generated -> SecurityJourneyIntegrity.requireGeneratedTests(
            scope, exactSources, exactPlan, generated));
        safetyPolicy.requireEnvironment(
            scope, value.environment(), exactPlan, value.requestedAt());
        Prepared prepared = new Prepared(exactSources, exactModel, exactPlan);
        Instant createdAt = exactGenerated.map(GeneratedTestBundle::createdAt)
            .orElse(exactPlan.createdAt());
        return appendExact(initialSnapshot(value, prepared, exactGenerated, createdAt));
    }

    public Mono<SecurityJourneySnapshot> approveDangerousActions(
        ApproveDangerousActionsCommand command
    ) {
        ApproveDangerousActionsCommand value = Objects.requireNonNull(command, "command");
        SecurityJourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.stage() != JourneyStage.PLANNED
            || current.plan().dangerousScenarioIds().isEmpty()) {
            return Mono.error(new IllegalStateException("DANGEROUS_ACTION_APPROVAL_NOT_APPLICABLE"));
        }
        safetyPolicy.requireEnvironment(
            current.scope(), current.environment(), current.plan(), value.requestedAt()
        );
        EvidenceRef evidence = value.approvalEvidence();
        boolean exact = evidence.verified()
            && evidence.kind() == EvidenceKind.APPROVAL
            && evidence.scopeHash().equals(current.scope().scopeHash())
            && evidence.contentHash().equals(current.plan().dangerousScenarioSetHash())
            && !evidence.observedAt().isBefore(current.createdAt())
            && !evidence.observedAt().isAfter(value.requestedAt());
        if (!exact) {
            return Mono.error(new SecurityException("DANGEROUS_ACTION_APPROVAL_EVIDENCE_INVALID"));
        }
        DangerousActionApproval unhashed = new DangerousActionApproval(
            value.approvalId(), current.scope().scopeHash(), current.journeyId(),
            current.snapshotHash(), current.plan().planHash(), current.environment().environmentHash(),
            current.plan().dangerousScenarioSetHash(), value.actorId(), value.decision(), evidence,
            value.requestedAt(), NO_HASH
        );
        DangerousActionApproval approval = new DangerousActionApproval(
            unhashed.approvalId(), unhashed.scopeHash(), unhashed.journeyId(),
            unhashed.plannedSnapshotHash(), unhashed.planHash(), unhashed.environmentHash(),
            unhashed.dangerousScenarioSetHash(), unhashed.actorId(), unhashed.decision(),
            unhashed.evidence(), unhashed.decidedAt(), SecurityJourneyHashing.approvalHash(unhashed)
        );
        JourneyStage stage = value.decision() == ApprovalDecision.APPROVED
            ? JourneyStage.DANGEROUS_ACTIONS_APPROVED
            : JourneyStage.DANGEROUS_ACTIONS_REJECTED;
        SecurityJourneySnapshot next = snapshot(
            current, stage, Optional.of(approval), Optional.empty(), Optional.empty(),
            value.idempotencyKey(), SecurityJourneyHashing.approveCommandHash(value), value.requestedAt()
        );
        transitions.requireTransition(current.stage(), stage, true);
        return appendExact(next);
    }

    public Mono<SecurityJourneySnapshot> execute(ExecuteCommand command) {
        ExecuteCommand value = Objects.requireNonNull(command, "command");
        SecurityJourneySnapshot current = requireCurrent(value.snapshot(), value.requestedAt());
        if (current.plan().status() != PlanStatus.READY) {
            return Mono.error(new IllegalStateException("SECURITY_PLAN_NOT_EXECUTABLE"));
        }
        boolean dangerous = !current.plan().dangerousScenarioIds().isEmpty();
        if ((!dangerous && current.stage() != JourneyStage.PLANNED)
            || (dangerous && current.stage() != JourneyStage.DANGEROUS_ACTIONS_APPROVED)) {
            return Mono.error(new IllegalStateException("SECURITY_EXECUTION_STAGE_INVALID"));
        }
        safetyPolicy.requireEnvironment(
            current.scope(), current.environment(), current.plan(), value.requestedAt()
        );
        safetyPolicy.requireApproval(current, value.requestedAt());
        SecurityExecutionRequest request = executionVerifier.request(
            current, value.requestId(), value.idempotencyKey(), value.requestedAt()
        );
        return sandboxGateway.start(request)
            .switchIfEmpty(Mono.error(new IllegalStateException("SECURITY_SANDBOX_RUN_NOT_ACCEPTED")))
            .flatMap(handle -> sandboxGateway.fetchOfficial(handle)
                .switchIfEmpty(Mono.error(new IllegalStateException("SECURITY_OFFICIAL_RECEIPT_MISSING")))
                .map(authoritative -> executionVerifier.verify(
                    value.receiptId(), current, request, handle, authoritative
                )))
            .map(receipt -> {
                SecurityAssessment assessment = assessmentEvaluator.evaluate(current, receipt);
                SecurityJourneySnapshot next = snapshot(
                    current, JourneyStage.EXECUTED, current.approval(), Optional.of(receipt),
                    Optional.of(assessment), value.idempotencyKey(),
                    SecurityJourneyHashing.executeCommandHash(value), receipt.verifiedAt()
                );
                transitions.requireTransition(current.stage(), next.stage(), dangerous);
                return next;
            })
            .flatMap(this::appendExact);
    }

    private SecurityJourneySnapshot initialSnapshot(
        PrepareCommand command,
        Prepared prepared,
        Optional<GeneratedTestBundle> generated,
        Instant createdAt
    ) {
        SecurityJourneySnapshot unhashed = new SecurityJourneySnapshot(
            command.journeyId(), command.sourceRequest().scope(), 1, JourneyStage.PLANNED,
            NO_HASH, prepared.sources(), prepared.model(), prepared.plan(), generated,
            command.environment(), Optional.empty(), Optional.empty(), Optional.empty(),
            command.idempotencyKey(), SecurityJourneyHashing.prepareCommandHash(command),
            createdAt, NO_HASH
        );
        SecurityJourneySnapshot result = withHash(unhashed);
        transitions.requireInitial(result.stage());
        SecurityJourneyIntegrity.requireSnapshot(result);
        return result;
    }

    private SecurityJourneySnapshot snapshot(
        SecurityJourneySnapshot current,
        JourneyStage stage,
        Optional<DangerousActionApproval> approval,
        Optional<VerifiedSecurityExecutionReceipt> receipt,
        Optional<SecurityAssessment> assessment,
        String idempotencyKey,
        String commandHash,
        Instant createdAt
    ) {
        SecurityJourneySnapshot unhashed = new SecurityJourneySnapshot(
            current.journeyId(), current.scope(), current.sequence() + 1, stage,
            current.snapshotHash(), current.sources(), current.ruleModel(), current.plan(),
            current.generatedTests(), current.environment(), approval, receipt, assessment,
            idempotencyKey, commandHash, createdAt, NO_HASH
        );
        SecurityJourneySnapshot result = withHash(unhashed);
        SecurityJourneyIntegrity.requireSnapshot(result);
        return result;
    }

    private SecurityJourneySnapshot withHash(SecurityJourneySnapshot value) {
        return new SecurityJourneySnapshot(
            value.journeyId(), value.scope(), value.sequence(), value.stage(),
            value.previousSnapshotHash(), value.sources(), value.ruleModel(), value.plan(),
            value.generatedTests(), value.environment(), value.approval(), value.executionReceipt(),
            value.assessment(), value.lastIdempotencyKey(), value.lastCommandHash(),
            value.createdAt(), SecurityJourneyHashing.snapshotHash(value)
        );
    }

    private SecurityJourneySnapshot requireCurrent(
        SecurityJourneySnapshot snapshot,
        Instant requestedAt
    ) {
        SecurityJourneyIntegrity.requireSnapshot(snapshot);
        if (requestedAt.isBefore(snapshot.createdAt())) {
            throw new IllegalArgumentException("J5_COMMAND_PRECEDES_SNAPSHOT");
        }
        return snapshot;
    }

    private Mono<SecurityJourneySnapshot> appendExact(SecurityJourneySnapshot expected) {
        SecurityJourneyIntegrity.requireSnapshot(expected);
        return repository.append(expected)
            .switchIfEmpty(Mono.error(new IllegalStateException("J5_SNAPSHOT_NOT_STORED")))
            .flatMap(stored -> expected.equals(stored)
                ? Mono.just(stored)
                : Mono.error(new IllegalStateException("J5_SNAPSHOT_STORAGE_MISMATCH")));
    }

    private record Prepared(
        AuthoritativeSourceBundle sources,
        AccessRuleModel model,
        SecurityTestPlan plan
    ) {
    }
}
