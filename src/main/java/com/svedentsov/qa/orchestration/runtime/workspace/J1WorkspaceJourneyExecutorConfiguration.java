package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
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
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.ApproveRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PrepareRequirementJourneyUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PublishRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeAction;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeOperation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageDepth;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.CoverageTargetType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateFinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.DuplicateScan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.JourneyState;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PreparedChangeSetSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PublicationCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PublicationReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.QualityReview;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.QualityVerdict;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Risk;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.RiskCategory;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.RiskLevel;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestPriority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TestStep;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublicationKey;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementTmsPublisher;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator.ApprovalState;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.RISK_MODEL;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_DRAFT;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TEST_REVIEW;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.TMS_PUBLISH;

/** Registers J1 only when its verified-input, durable gate, repository and real TMS path exist. */
@Configuration(proxyBeanMethods = false)
public class J1WorkspaceJourneyExecutorConfiguration {

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class, WorkspaceExecutionArtifactStore.class})
    J1WorkspaceArtifactSupport j1WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        return new J1WorkspaceArtifactSupport(contextReader, artifactStore, objectMapper);
    }

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class, WorkspaceExecutionArtifactStore.class})
    WorkspaceJourneyCapabilityContracts.Executor j1RequirementAnalysisExecutor(
            J1WorkspaceArtifactSupport support
    ) {
        return new J1RequirementAnalysisExecutor(support);
    }

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class, WorkspaceExecutionArtifactStore.class})
    WorkspaceJourneyCapabilityContracts.Executor j1RiskModelExecutor(
            J1WorkspaceArtifactSupport support
    ) {
        return new J1RiskModelExecutor(support);
    }

    @Bean
    @ConditionalOnBean({WorkspaceJourneyContextArtifactReader.class, WorkspaceExecutionArtifactStore.class})
    WorkspaceJourneyCapabilityContracts.Executor j1TestDraftExecutor(
            J1WorkspaceArtifactSupport support
    ) {
        return new J1TestDraftExecutor(support);
    }

    @Bean
    @ConditionalOnBean({
            WorkspaceJourneyContextArtifactReader.class,
            WorkspaceExecutionArtifactStore.class,
            PrepareRequirementJourneyUseCase.class,
            RequirementPublishPauseCoordinator.class,
            TestCaseRepository.class,
            TestCaseProjectRepository.class
    })
    WorkspaceJourneyCapabilityContracts.Executor j1TestReviewExecutor(
            J1WorkspaceArtifactSupport support,
            PrepareRequirementJourneyUseCase prepare,
            RequirementPublishPauseCoordinator pauses,
            TestCaseRepository testCaseRepository,
            TestCaseProjectRepository projectRepository
    ) {
        return new J1TestReviewExecutor(
                support, prepare, pauses, testCaseRepository, projectRepository);
    }

    @Bean
    @ConditionalOnBean({
            WorkspaceJourneyContextArtifactReader.class,
            WorkspaceExecutionArtifactStore.class,
            PrepareRequirementJourneyUseCase.class,
            ApproveRequirementChangeSetUseCase.class,
            PublishRequirementChangeSetUseCase.class,
            RequirementPublishPauseCoordinator.class,
            RequirementTmsPublisher.class
    })
    WorkspaceJourneyCapabilityContracts.Executor j1TmsPublishExecutor(
            J1WorkspaceArtifactSupport support,
            PrepareRequirementJourneyUseCase prepare,
            ApproveRequirementChangeSetUseCase approve,
            PublishRequirementChangeSetUseCase publish,
            RequirementPublishPauseCoordinator pauses
    ) {
        return new J1TmsPublishExecutor(support, prepare, approve, publish, pauses);
    }
}

abstract class AbstractJ1Executor implements WorkspaceJourneyCapabilityContracts.Executor {

    final J1WorkspaceArtifactSupport support;
    private final Binding binding;

    AbstractJ1Executor(J1WorkspaceArtifactSupport support, RequiredCapability capability, String executorId) {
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
            throw failed("J1_EXECUTOR_ARTIFACT_CONTRACT_INVALID");
        }
        String evidenceHash = support.hash(artifacts);
        Map<String, Object> checks = new LinkedHashMap<>();
        command.requiredChecks().forEach(check -> checks.put(check, Map.of(
                "status", "PASSED",
                "evidenceHash", evidenceHash,
                "executorId", binding.executorId())));
        return new Result(summary, artifacts, checks);
    }

    final WorkspaceJourneyCapabilityUnavailableException blocked(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.BLOCKED);
    }

    final WorkspaceJourneyCapabilityUnavailableException notEvaluated(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
    }

    final WorkspaceJourneyCapabilityUnavailableException failed(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                binding.capabilityId(), code, AgentTaskExecutionHandler.Disposition.FAILED);
    }

    final Scope scope(Command command) {
        return new Scope(
                command.scope().tenantId(),
                command.scope().projectId(),
                command.scope().sessionId());
    }
}

final class J1RequirementAnalysisExecutor extends AbstractJ1Executor {

    J1RequirementAnalysisExecutor(J1WorkspaceArtifactSupport support) {
        super(support, REQUIREMENT_ANALYSIS, "j1-requirement-analysis-rules-v1");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.requirement(command).map(source -> {
            Requirement requirement = source.requirement();
            List<String> questions = new ArrayList<>(requirement.openQuestions());
            requirement.acceptanceCriteria().stream()
                    .filter(criterion -> !criterion.verifiable())
                    .map(criterion -> "Acceptance criterion " + criterion.criterionId()
                            + " is not marked verifiable: " + criterion.statement())
                    .forEach(questions::add);
            if (requirement.acceptanceCriteria().isEmpty()) {
                questions.add("At least one verifiable acceptance criterion is required.");
            }
            if (!questions.isEmpty()) {
                throw blocked("J1_REQUIREMENT_CLARIFICATION_REQUIRED");
            }
            RequirementSetArtifact set = new RequirementSetArtifact(
                    "j1-requirement-set-v1", requirement,
                    source.sourceArtifactId(), source.sourceContentHash());
            ClarificationArtifact clarification = new ClarificationArtifact(
                    "j1-clarification-decision-v1", requirement.requirementId(),
                    "CLEAR", List.of(), "deterministic-verifiability-rules-v1",
                    support.hash(List.of(requirement.requirementId(), requirement.acceptanceCriteria())));
            return result(command, "Verified requirement and acceptance criteria are unambiguous.",
                    support.artifacts(
                            "j1.requirement-set", set,
                            "j1.clarification-decision", clarification));
        });
    }
}

final class J1RiskModelExecutor extends AbstractJ1Executor {

    J1RiskModelExecutor(J1WorkspaceArtifactSupport support) {
        super(support, RISK_MODEL, "j1-risk-model-rules-v1");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.parent(command, "j1.requirement-set", RequirementSetArtifact.class),
                support.parent(command, "j1.clarification-decision", ClarificationArtifact.class)
        ).map(tuple -> {
            Requirement requirement = tuple.getT1().requirement();
            ClarificationArtifact clarification = tuple.getT2();
            if (!requirement.requirementId().equals(clarification.requirementId())
                    || !"CLEAR".equals(clarification.decision())) {
                throw blocked("J1_REQUIREMENT_CLARIFICATION_REQUIRED");
            }
            List<Risk> risks = requirement.acceptanceCriteria().stream()
                    .map(criterion -> risk(requirement, criterion))
                    .toList();
            RiskModelArtifact artifact = new RiskModelArtifact(
                    "j1-risk-model-v1", requirement.requirementId(), risks,
                    "deterministic-risk-taxonomy-v1", support.hash(risks));
            return result(command, "Deterministic risks are linked to every acceptance criterion.",
                    support.artifacts("j1.risk-model", artifact));
        });
    }

    private Risk risk(Requirement requirement, AcceptanceCriterion criterion) {
        String text = (requirement.title() + " " + requirement.statement() + " "
                + criterion.statement()).toLowerCase(Locale.ROOT);
        RiskCategory category;
        RiskLevel level;
        if (contains(text, "auth", "permission", "role", "access", "token", "password",
                "security", "доступ", "роль", "парол")) {
            category = RiskCategory.SECURITY;
            level = RiskLevel.HIGH;
        } else if (contains(text, "privacy", "pii", "personal data", "database", "данн")) {
            category = RiskCategory.DATA;
            level = RiskLevel.HIGH;
        } else if (contains(text, "payment", "money", "order", "billing", "оплат", "заказ")) {
            category = RiskCategory.BUSINESS;
            level = RiskLevel.HIGH;
        } else if (contains(text, "latency", "performance", "throughput", "timeout", "производ")) {
            category = RiskCategory.PERFORMANCE;
            level = RiskLevel.MEDIUM;
        } else if (contains(text, "api", "integration", "external", "webhook", "интеграц")) {
            category = RiskCategory.INTEGRATION;
            level = RiskLevel.MEDIUM;
        } else {
            category = RiskCategory.FUNCTIONAL;
            level = RiskLevel.MEDIUM;
        }
        UUID id = support.stableUuid("risk", requirement.requirementId(),
                criterion.criterionId(), category, criterion.statement());
        return new Risk(
                id, category, level,
                "Failure to satisfy criterion " + criterion.criterionId() + ": "
                        + criterion.statement(),
                List.of(criterion.criterionId()),
                "Verify the criterion with explicit positive and risk-oriented evidence.");
    }

    private boolean contains(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}

final class J1TestDraftExecutor extends AbstractJ1Executor {

    J1TestDraftExecutor(J1WorkspaceArtifactSupport support) {
        super(support, TEST_DRAFT, "j1-test-draft-rules-v1");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                support.requirement(command),
                support.parent(command, "j1.risk-model", RiskModelArtifact.class)
        ).map(tuple -> {
            Requirement requirement = tuple.getT1().requirement();
            RiskModelArtifact model = tuple.getT2();
            if (!requirement.requirementId().equals(model.requirementId())) {
                throw failed("J1_RISK_REQUIREMENT_SUBSTITUTION");
            }
            TestPlan plan = plan(requirement, model.risks());
            List<TestCase> candidates = candidates(requirement, model.risks());
            CoverageMatrixArtifact unsignedCoverage = new CoverageMatrixArtifact(
                    "j1-coverage-matrix-v2", requirement.requirementId(),
                    model.risks(), plan, coverageRows(plan, candidates),
                    J1WorkspaceArtifactSupport.ZERO_HASH);
            CoverageMatrixArtifact coverage = unsignedCoverage.withEvidenceHash(
                    support.coverageEvidenceHash(unsignedCoverage));
            DraftChangeSetArtifact drafts = new DraftChangeSetArtifact(
                    "j1-test-case-change-set-v1", requirement.requirementId(),
                    candidates, "deterministic-test-draft-rules-v1",
                    support.hash(candidates));
            return result(command, "Draft tests cover every criterion and each high risk.",
                    support.artifacts(
                            "j1.coverage-matrix", coverage,
                            "j1.test-case-change-set", drafts));
        });
    }

    private TestPlan plan(Requirement requirement, List<Risk> risks) {
        List<CoverageTarget> targets = new ArrayList<>();
        requirement.acceptanceCriteria().forEach(criterion -> targets.add(new CoverageTarget(
                CoverageTargetType.ACCEPTANCE_CRITERION,
                criterion.criterionId(), CoverageDepth.NORMAL,
                "Every verified acceptance criterion requires direct test evidence.")));
        risks.forEach(risk -> targets.add(new CoverageTarget(
                CoverageTargetType.RISK, risk.riskId().toString(),
                risk.level() == RiskLevel.HIGH || risk.level() == RiskLevel.CRITICAL
                        ? CoverageDepth.DEEP : CoverageDepth.NORMAL,
                "Risk coverage depth follows the deterministic risk level.")));
        return new TestPlan(
                support.stableUuid("plan", requirement.requirementId(), targets),
                requirement.requirementId(), targets,
                requirement.businessRules(), List.of(),
                "One positive case per acceptance criterion plus one risk-oriented case "
                        + "for every HIGH or CRITICAL risk.");
    }

    private List<TestCase> candidates(Requirement requirement, List<Risk> risks) {
        Map<String, List<Risk>> byCriterion = new HashMap<>();
        risks.forEach(risk -> risk.affectedCriterionIds().forEach(criterion ->
                byCriterion.computeIfAbsent(criterion, ignored -> new ArrayList<>()).add(risk)));
        List<TestCase> result = new ArrayList<>();
        for (AcceptanceCriterion criterion : requirement.acceptanceCriteria()) {
            List<Risk> linked = byCriterion.getOrDefault(criterion.criterionId(), List.of());
            String stable = support.stableKey(requirement.requirementId(),
                    criterion.criterionId(), "positive");
            result.add(new TestCase(
                    support.stableUuid("test", requirement.requirementId(), stable),
                    stable,
                    "Verify " + criterion.criterionId() + ": " + criterion.statement(),
                    linked.stream().anyMatch(risk -> risk.level() == RiskLevel.HIGH
                            || risk.level() == RiskLevel.CRITICAL)
                            ? TestPriority.HIGH : TestPriority.MEDIUM,
                    TestKind.POSITIVE,
                    requirement.businessRules(),
                    List.of(new TestStep(
                            1,
                            "Exercise the behavior defined by acceptance criterion "
                                    + criterion.criterionId() + ".",
                            criterion.statement())),
                    List.of(criterion.criterionId()),
                    linked.stream().map(Risk::riskId).toList(),
                    List.of("j1", "acceptance", "positive")));
        }
        risks.stream()
                .filter(risk -> risk.level() == RiskLevel.HIGH || risk.level() == RiskLevel.CRITICAL)
                .forEach(risk -> {
                    String criterionId = risk.affectedCriterionIds().getFirst();
                    String stable = support.stableKey(requirement.requirementId(),
                            criterionId, risk.riskId().toString(), "risk");
                    result.add(new TestCase(
                            support.stableUuid("test", requirement.requirementId(), stable),
                            stable,
                            "Protect against " + risk.category() + " risk for " + criterionId,
                            risk.level() == RiskLevel.CRITICAL
                                    ? TestPriority.CRITICAL : TestPriority.HIGH,
                            risk.category() == RiskCategory.SECURITY
                                    ? TestKind.SECURITY : TestKind.NEGATIVE,
                            requirement.businessRules(),
                            List.of(new TestStep(
                                    1,
                                    "Exercise the adverse condition: " + risk.description(),
                                    risk.mitigation())),
                            List.of(criterionId), List.of(risk.riskId()),
                            List.of("j1", "risk", risk.category().name().toLowerCase(Locale.ROOT))));
                });
        return List.copyOf(result);
    }

    private List<CoverageRow> coverageRows(TestPlan plan, List<TestCase> candidates) {
        List<CoverageRow> result = new ArrayList<>();
        for (CoverageTarget target : plan.coverageTargets()) {
            List<UUID> matching = candidates.stream().filter(candidate ->
                            target.type() == CoverageTargetType.ACCEPTANCE_CRITERION
                                    ? candidate.criterionIds().contains(target.referenceId())
                                    : candidate.riskIds().stream().map(UUID::toString).toList()
                                    .contains(target.referenceId()))
                    .map(TestCase::testCaseId).toList();
            if (matching.isEmpty()) {
                throw failed("J1_DRAFT_COVERAGE_GAP");
            }
            result.add(new CoverageRow(target.type(), target.referenceId(), matching));
        }
        return List.copyOf(result);
    }
}

final class J1TestReviewExecutor extends AbstractJ1Executor {

    private final PrepareRequirementJourneyUseCase prepare;
    private final RequirementPublishPauseCoordinator pauses;
    private final TestCaseRepository repository;
    private final TestCaseProjectRepository projectRepository;

    J1TestReviewExecutor(
            J1WorkspaceArtifactSupport support,
            PrepareRequirementJourneyUseCase prepare,
            RequirementPublishPauseCoordinator pauses,
            TestCaseRepository repository,
            TestCaseProjectRepository projectRepository
    ) {
        super(support, TEST_REVIEW, "j1-project-review-and-dedup-v2");
        this.prepare = Objects.requireNonNull(prepare, "prepare");
        this.pauses = Objects.requireNonNull(pauses, "pauses");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return Mono.zip(
                        support.requirement(command),
                        support.parent(command, "j1.coverage-matrix", CoverageMatrixArtifact.class),
                        support.parent(command, "j1.test-case-change-set", DraftChangeSetArtifact.class),
                        repository.findAllByProjectIdOrderByCreatedAtDesc(command.scope().projectId())
                                .collectList(),
                        projectRepository.findById(command.scope().projectId())
                                .filter(project -> project.getStatus() == TestCaseProject.ProjectStatus.ACTIVE)
                                .switchIfEmpty(Mono.error(notEvaluated(
                                        "J1_ACTIVE_TMS_PROJECT_MISSING"))))
                .flatMap(tuple -> review(command, tuple.getT1().requirement(),
                        tuple.getT2(), tuple.getT3(), tuple.getT4()));
    }

    private Mono<Result> review(
            Command command,
            Requirement requirement,
            CoverageMatrixArtifact coverage,
            DraftChangeSetArtifact drafts,
            List<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> existing
    ) {
        if (!requirement.requirementId().equals(coverage.requirementId())
                || !requirement.requirementId().equals(coverage.plan().requirementId())
                || !requirement.requirementId().equals(drafts.requirementId())) {
            return Mono.error(failed("J1_DRAFT_REQUIREMENT_SUBSTITUTION"));
        }
        List<UUID> coverageCandidateCaseIds = exactCoverageCandidateCaseIds(coverage, drafts);
        DuplicateScan duplicates = duplicateScan(command, drafts.candidates(), existing);
        List<QualityReview> reviews = drafts.candidates().stream()
                .map(this::qualityReview)
                .toList();
        UUID journeyId = support.stableUuid("journey", command.workspaceId(), command.runId(),
                requirement.requirementId());
        UUID changeSetId = support.stableUuid("change-set", command.workspaceId(), command.runId(),
                requirement.requirementId(), drafts.candidatesHash());
        PrepareCommand prepareCommand = new PrepareCommand(
                journeyId, changeSetId, command.workspaceId(),
                "workspace-j1:" + command.runId(), scope(command), requirement,
                coverage.risks(), coverage.plan(), drafts.candidates(), duplicates, reviews,
                "workspace-run:" + command.runId());
        return prepare.prepare(prepareCommand)
                .flatMap(prepared -> {
                    if (prepared.state() != JourneyState.READY_FOR_APPROVAL
                            || prepared.changeSetId() == null
                            || prepared.changeSetHash().isBlank()) {
                        return Mono.error(blocked("J1_REVIEW_GATE_BLOCKED:" + prepared.state()));
                    }
                    return prepare.findPreparedChangeSet(
                                    command.workspaceId(), journeyId, changeSetId, scope(command))
                            .switchIfEmpty(Mono.error(failed("J1_PREPARED_CHANGE_SET_MISSING")))
                            .flatMap(snapshot -> pauses.register(
                                            new RequirementPublishPauseCoordinator.RegistrationCommand(
                                                    command.workspaceId(), command.runId(), command.stepId(),
                                                    journeyId, changeSetId, snapshot.changeSetHash(),
                                                    scope(command)))
                                    .map(registration -> reviewResult(
                                            command, requirement, coverage, drafts,
                                            coverageCandidateCaseIds, snapshot, registration,
                                            duplicates, reviews, existing)));
                });
    }

    List<UUID> exactCoverageCandidateCaseIds(
            CoverageMatrixArtifact coverage,
            DraftChangeSetArtifact drafts
    ) {
        if (!drafts.candidatesHash().equals(support.hash(drafts.candidates()))
                || !support.hasValidCoverageEvidence(coverage)) {
            throw failed("J1_DRAFT_EVIDENCE_HASH_MISMATCH");
        }
        Set<UUID> draftIds = new LinkedHashSet<>();
        for (TestCase candidate : drafts.candidates()) {
            if (!draftIds.add(candidate.testCaseId())) {
                throw failed("J1_DRAFT_CANDIDATE_DUPLICATED");
            }
        }
        Set<UUID> coveredIds = new LinkedHashSet<>();
        for (CoverageRow row : coverage.rows()) {
            if (row.candidateCaseIds() == null || row.candidateCaseIds().isEmpty()
                    || new HashSet<>(row.candidateCaseIds()).size() != row.candidateCaseIds().size()
                    || !draftIds.containsAll(row.candidateCaseIds())) {
                throw failed("J1_DRAFT_COVERAGE_BINDING_INVALID");
            }
            coveredIds.addAll(row.candidateCaseIds());
        }
        if (!coveredIds.equals(draftIds)) {
            throw failed("J1_DRAFT_COVERAGE_BINDING_INVALID");
        }
        return drafts.candidates().stream().map(TestCase::testCaseId).toList();
    }

    private Result reviewResult(
            Command command,
            Requirement requirement,
            CoverageMatrixArtifact coverage,
            DraftChangeSetArtifact drafts,
            List<UUID> coverageCandidateCaseIds,
            PreparedChangeSetSnapshot snapshot,
            RequirementPublishPauseCoordinator.Registration registration,
            DuplicateScan duplicates,
            List<QualityReview> reviews,
            List<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> existing
    ) {
        validatePreparedSnapshot(
                requirement, coverage, drafts, coverageCandidateCaseIds, snapshot);
        List<ChangeOperation> operations = List.copyOf(snapshot.changeSet().operations());
        List<SkippedDuplicateBinding> skippedDuplicateBindings = skippedDuplicateBindings(
                command, operations, duplicates, existing);
        ReviewArtifact unsigned = new ReviewArtifact(
                "j1-review-and-dedup-v2",
                requirement.requirementId(), coverage.evidenceHash(), coverageCandidateCaseIds,
                snapshot.journeyId(), snapshot.changeSet().changeSetId(),
                snapshot.changeSetHash(), snapshot.candidatesHash(),
                operations, skippedDuplicateBindings,
                registration.pauseId(), registration.publicationId(),
                registration.publishStepId(), registration.publishTaskId(),
                registration.approvalId(), registration.approvalExpiresAt(),
                duplicates, reviews, existing.size(),
                J1WorkspaceArtifactSupport.ZERO_HASH);
        ReviewArtifact artifact = unsigned.withEvidenceHash(
                support.hashWithoutField(unsigned, "evidenceHash"));
        return result(command,
                "Project duplicates and quality were checked; exact approval is now pending.",
                support.artifacts("j1.review-and-dedup", artifact));
    }

    private void validatePreparedSnapshot(
            Requirement requirement,
            CoverageMatrixArtifact coverage,
            DraftChangeSetArtifact drafts,
            List<UUID> coverageCandidateCaseIds,
            PreparedChangeSetSnapshot snapshot
    ) {
        if (!snapshot.changeSet().requirementId().equals(requirement.requirementId())
                || !snapshot.changeSet().planId().equals(coverage.plan().planId())
                || !snapshot.candidates().equals(drafts.candidates())
                || !snapshot.candidatesHash().equals(drafts.candidatesHash())
                || !snapshot.candidatesHash().equals(support.hash(snapshot.candidates()))
                || !new LinkedHashSet<>(snapshot.changeSet().operations().stream()
                .map(ChangeOperation::candidateCaseId).toList())
                .equals(new LinkedHashSet<>(coverageCandidateCaseIds))) {
            throw failed("J1_PREPARED_CHANGE_SET_BINDING_INVALID");
        }
    }

    private List<SkippedDuplicateBinding> skippedDuplicateBindings(
            Command command,
            List<ChangeOperation> operations,
            DuplicateScan duplicates,
            List<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> existing
    ) {
        Map<UUID, DuplicateFinding> findings = new HashMap<>();
        duplicates.findings().forEach(finding -> findings.put(finding.candidateCaseId(), finding));
        Map<UUID, com.svedentsov.qa.tms.domain.testcase.entity.TestCase> projectCases = new HashMap<>();
        existing.stream()
                .filter(item -> item.getId() != null && command.scope().projectId().equals(item.getProjectId()))
                .forEach(item -> projectCases.put(item.getId(), item));
        List<SkippedDuplicateBinding> result = new ArrayList<>();
        for (ChangeOperation operation : operations) {
            if (operation.action() != ChangeAction.SKIP_DUPLICATE) {
                continue;
            }
            DuplicateFinding finding = findings.get(operation.candidateCaseId());
            UUID existingCaseId;
            try {
                existingCaseId = UUID.fromString(operation.targetTmsCaseId());
            } catch (RuntimeException error) {
                throw failed("J1_SKIPPED_DUPLICATE_IDENTITY_INVALID");
            }
            com.svedentsov.qa.tms.domain.testcase.entity.TestCase existingCase =
                    projectCases.get(existingCaseId);
            if (finding == null
                    || finding.decision() != DuplicateDecision.SKIP_AS_DUPLICATE
                    || !finding.existingTmsCaseId().equals(operation.targetTmsCaseId())
                    || existingCase == null) {
                throw failed("J1_SKIPPED_DUPLICATE_IDENTITY_INVALID");
            }
            result.add(new SkippedDuplicateBinding(
                    operation.candidateCaseId(), existingCaseId, existingCase.getProjectId(),
                    finding.evidenceHash(), support.hash(support.tmsEvidence(existingCase))));
        }
        return List.copyOf(result);
    }

    private DuplicateScan duplicateScan(
            Command command,
            List<TestCase> candidates,
            List<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> existing
    ) {
        List<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> projectCases = existing.stream()
                .filter(item -> item.getId() != null && item.getProjectId() != null
                        && item.getProjectId().equals(command.scope().projectId()))
                .sorted(Comparator.comparing(item -> item.getId().toString()))
                .toList();
        List<DuplicateFinding> findings = new ArrayList<>();
        for (TestCase candidate : candidates) {
            Match best = null;
            for (com.svedentsov.qa.tms.domain.testcase.entity.TestCase stored : projectCases) {
                int similarity = similarity(candidate, stored);
                if (best == null || similarity > best.similarity()) {
                    best = new Match(stored, similarity);
                }
            }
            if (best == null || best.similarity() < 7_500) {
                continue;
            }
            boolean exact = best.similarity() >= 9_500
                    && support.normalize(candidate.title()).equals(support.normalize(best.testCase().getTitle()))
                    && support.normalize(expected(candidate))
                    .equals(support.normalize(best.testCase().getExpectedResult()));
            DuplicateKind kind = exact ? DuplicateKind.EXACT
                    : best.similarity() >= 8_500 ? DuplicateKind.SEMANTIC : DuplicateKind.RELATED;
            DuplicateDecision decision = exact ? DuplicateDecision.SKIP_AS_DUPLICATE
                    : best.similarity() >= 9_000
                    ? DuplicateDecision.NEEDS_REVIEW : DuplicateDecision.KEEP_SEPARATE;
            findings.add(new DuplicateFinding(
                    candidate.testCaseId(), best.testCase().getId().toString(), kind,
                    best.similarity(), decision,
                    exact ? "Exact normalized title and expected result already exist in this project."
                            : "Deterministic token similarity against current project data.",
                    support.hash(List.of(candidate, support.tmsEvidence(best.testCase())))));
        }
        Instant completedAt = command.parentArtifacts().references().stream()
                .map(ParentArtifactReference::verifiedAt).max(Comparator.naturalOrder())
                .orElseThrow(() -> failed("J1_REVIEW_PARENT_TIME_MISSING"));
        return new DuplicateScan(
                support.stableUuid("duplicate-scan", command.workspaceId(), command.runId(),
                        candidates.stream().map(TestCase::testCaseId).toList(),
                        projectCases.stream().map(item -> item.getId().toString()).toList()),
                "project-test-case-deterministic-detector",
                "1.0.0",
                candidates.stream().map(TestCase::testCaseId).toList(), findings,
                support.hash(List.of(
                        candidates,
                        projectCases.stream().map(support::tmsEvidence).toList())),
                completedAt);
    }

    private int similarity(
            TestCase candidate,
            com.svedentsov.qa.tms.domain.testcase.entity.TestCase stored
    ) {
        Set<String> left = support.tokens(candidate.title() + " " + expected(candidate));
        Set<String> right = support.tokens(Objects.toString(stored.getTitle(), "") + " "
                + Objects.toString(stored.getExpectedResult(), ""));
        if (left.isEmpty() || right.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(left);
        intersection.retainAll(right);
        Set<String> union = new HashSet<>(left);
        union.addAll(right);
        return (int) Math.round(10_000.0 * intersection.size() / union.size());
    }

    private String expected(TestCase candidate) {
        return candidate.steps().stream().map(TestStep::expectedResult)
                .reduce((left, right) -> left + " " + right).orElse("");
    }

    private QualityReview qualityReview(TestCase candidate) {
        int clarity = candidate.title().length() >= 8
                && candidate.steps().stream().allMatch(step -> step.action().length() >= 8)
                ? 95 : 75;
        int atomicity = candidate.steps().size() <= 3 ? 95 : 80;
        int verifiability = candidate.steps().stream()
                .allMatch(step -> !step.expectedResult().isBlank()) ? 95 : 60;
        int traceability = !candidate.criterionIds().isEmpty() || !candidate.riskIds().isEmpty()
                ? 100 : 0;
        int dataCoverage = candidate.kind() == TestKind.POSITIVE ? 85 : 95;
        List<String> issues = new ArrayList<>();
        if (clarity < 80) issues.add("Title or actions are insufficiently explicit.");
        if (verifiability < 80) issues.add("Expected results are not observable.");
        if (traceability < 80) issues.add("No acceptance criterion or risk is linked.");
        int average = (clarity + atomicity + verifiability + traceability + dataCoverage) / 5;
        QualityVerdict verdict = clarity >= 70 && atomicity >= 70 && verifiability >= 70
                && traceability >= 70 && dataCoverage >= 70 && average >= 80
                ? QualityVerdict.PASSED : QualityVerdict.REWORK;
        return new QualityReview(
                candidate.testCaseId(), clarity, atomicity, verifiability,
                traceability, dataCoverage, verdict, issues,
                "deterministic-test-quality-reviewer", "1.0.0",
                support.hash(List.of(candidate, clarity, atomicity, verifiability,
                        traceability, dataCoverage, verdict, issues)));
    }

    private record Match(
            com.svedentsov.qa.tms.domain.testcase.entity.TestCase testCase,
            int similarity
    ) {
    }
}

final class J1TmsPublishExecutor extends AbstractJ1Executor {

    private final PrepareRequirementJourneyUseCase prepare;
    private final ApproveRequirementChangeSetUseCase approve;
    private final PublishRequirementChangeSetUseCase publish;
    private final RequirementPublishPauseCoordinator pauses;

    J1TmsPublishExecutor(
            J1WorkspaceArtifactSupport support,
            PrepareRequirementJourneyUseCase prepare,
            ApproveRequirementChangeSetUseCase approve,
            PublishRequirementChangeSetUseCase publish,
            RequirementPublishPauseCoordinator pauses
    ) {
        super(support, TMS_PUBLISH, "j1-exact-approved-local-tms-publisher-v2");
        this.prepare = Objects.requireNonNull(prepare, "prepare");
        this.approve = Objects.requireNonNull(approve, "approve");
        this.publish = Objects.requireNonNull(publish, "publish");
        this.pauses = Objects.requireNonNull(pauses, "pauses");
    }

    @Override
    public Mono<Result> execute(Command command) {
        return support.parent(command, "j1.review-and-dedup", ReviewArtifact.class)
                .flatMap(review -> pauses.find(review.pauseId())
                        .switchIfEmpty(Mono.error(notEvaluated(
                                "J1_EXACT_APPROVAL_REQUEST_MISSING")))
                        .flatMap(view -> publish(command, review, view)));
    }

    private Mono<Result> publish(
            Command command,
            ReviewArtifact review,
            RequirementPublishPauseCoordinator.PauseView view
    ) {
        if (!view.workspaceId().equals(command.workspaceId())
                || !view.runId().equals(command.runId())
                || !view.publishStepId().equals(command.stepId())
                || !view.pauseId().equals(review.pauseId())
                || !view.publicationId().equals(review.publicationId())
                || !view.journeyId().equals(review.journeyId())
                || !view.changeSetId().equals(review.changeSetId())
                || !view.changeSetHash().equals(review.changeSetHash())
                || !view.scope().equals(scope(command))) {
            return Mono.error(failed("J1_PUBLISH_PAUSE_SUBSTITUTION"));
        }
        if (view.approvalState() != ApprovalState.APPROVED) {
            AgentTaskExecutionHandler.Disposition disposition =
                    view.approvalState() == ApprovalState.PENDING
                            ? AgentTaskExecutionHandler.Disposition.NOT_EVALUATED
                            : AgentTaskExecutionHandler.Disposition.BLOCKED;
            return Mono.error(new WorkspaceJourneyApprovalPauseException(
                    RequirementPublishPauseCoordinator.FLOW_ID,
                    view.pauseId(), "J1_APPROVAL_" + view.approvalState(), disposition));
        }
        return pauses.approvedClaim(view.pauseId())
                .switchIfEmpty(Mono.error(new WorkspaceJourneyApprovalPauseException(
                        RequirementPublishPauseCoordinator.FLOW_ID,
                        view.pauseId(), "J1_APPROVAL_NOT_CURRENT",
                        AgentTaskExecutionHandler.Disposition.BLOCKED)))
                .flatMap(approve::approve)
                .then(prepare.findPreparedChangeSet(
                        command.workspaceId(), review.journeyId(), review.changeSetId(), scope(command)))
                .switchIfEmpty(Mono.error(failed("J1_PREPARED_CHANGE_SET_MISSING")))
                .flatMap(snapshot -> {
                    validateReviewBinding(command, review, snapshot);
                    return publish.publish(publication(command, view, snapshot))
                            .map(receipt -> result(command,
                                    "Exact approved test cases were committed to TMS with a server receipt.",
                                    support.artifacts("j1.tms-publish-receipt",
                                            publishArtifact(command, review, receipt))));
                })
                .onErrorResume(error -> pauses.find(view.pauseId())
                        .flatMap(current -> current.approvalState() == ApprovalState.APPROVED
                                ? Mono.<Result>error(error)
                                : Mono.<Result>error(new WorkspaceJourneyApprovalPauseException(
                                RequirementPublishPauseCoordinator.FLOW_ID,
                                current.pauseId(), "J1_APPROVAL_" + current.approvalState(),
                                AgentTaskExecutionHandler.Disposition.BLOCKED)))
                        .switchIfEmpty(Mono.<Result>error(error)));
    }

    private void validateReviewBinding(
            Command command,
            ReviewArtifact review,
            PreparedChangeSetSnapshot snapshot
    ) {
        if (!"j1-review-and-dedup-v2".equals(review.schemaVersion())
                || !review.evidenceHash().equals(support.hashWithoutField(review, "evidenceHash"))
                || !review.changeSetId().equals(snapshot.changeSet().changeSetId())
                || !review.requirementId().equals(snapshot.changeSet().requirementId())
                || !review.changeSetHash().equals(snapshot.changeSetHash())
                || !review.candidatesHash().equals(snapshot.candidatesHash())
                || !review.candidatesHash().equals(support.hash(snapshot.candidates()))
                || !review.changeOperations().equals(snapshot.changeSet().operations())
                || !new LinkedHashSet<>(review.coverageCandidateCaseIds()).equals(
                new LinkedHashSet<>(review.changeOperations().stream()
                        .map(ChangeOperation::candidateCaseId).toList()))
                || new HashSet<>(review.coverageCandidateCaseIds()).size()
                != review.coverageCandidateCaseIds().size()
                || !support.isHash(review.coverageEvidenceHash())) {
            throw failed("J1_REVIEW_CHANGE_SET_BINDING_INVALID");
        }
        validateSkippedDuplicateBindings(command, review);
    }

    private void validateSkippedDuplicateBindings(Command command, ReviewArtifact review) {
        Map<UUID, ChangeOperation> skipped = new LinkedHashMap<>();
        review.changeOperations().stream()
                .filter(operation -> operation.action() == ChangeAction.SKIP_DUPLICATE)
                .forEach(operation -> skipped.put(operation.candidateCaseId(), operation));
        Map<UUID, SkippedDuplicateBinding> bindings = new LinkedHashMap<>();
        for (SkippedDuplicateBinding binding : review.skippedDuplicateBindings()) {
            if (bindings.put(binding.candidateCaseId(), binding) != null
                    || !command.scope().projectId().equals(binding.existingTmsProjectId())
                    || !support.isHash(binding.duplicateFindingEvidenceHash())
                    || !support.isHash(binding.existingTmsCaseEvidenceHash())) {
                throw failed("J1_SKIPPED_DUPLICATE_BINDING_INVALID");
            }
            ChangeOperation operation = skipped.get(binding.candidateCaseId());
            if (operation == null
                    || !operation.targetTmsCaseId().equals(binding.existingTmsCaseId().toString())) {
                throw failed("J1_SKIPPED_DUPLICATE_BINDING_INVALID");
            }
        }
        if (!bindings.keySet().equals(skipped.keySet())) {
            throw failed("J1_SKIPPED_DUPLICATE_BINDING_INVALID");
        }
    }

    private PublishReceiptArtifact publishArtifact(
            Command command,
            ReviewArtifact review,
            PublicationReceipt receipt
    ) {
        if (!receipt.publicationId().equals(review.publicationId())
                || !receipt.journeyId().equals(review.journeyId())
                || !receipt.changeSetId().equals(review.changeSetId())) {
            throw failed("J1_TMS_RECEIPT_REVIEW_BINDING_INVALID");
        }
        Map<UUID, ChangeAction> expectedPublished = new LinkedHashMap<>();
        Set<UUID> skipped = new LinkedHashSet<>();
        for (ChangeOperation operation : review.changeOperations()) {
            if (operation.action() == ChangeAction.SKIP_DUPLICATE) {
                skipped.add(operation.candidateCaseId());
            } else if (expectedPublished.put(operation.candidateCaseId(), operation.action()) != null) {
                throw failed("J1_REVIEW_OPERATION_DUPLICATED");
            }
        }
        Map<UUID, ChangeAction> actualPublished = new LinkedHashMap<>();
        receipt.publishedCases().forEach(item -> {
            if (actualPublished.put(item.candidateCaseId(), item.action()) != null) {
                throw failed("J1_TMS_RECEIPT_CASE_DUPLICATED");
            }
        });
        Set<UUID> accounted = new LinkedHashSet<>(actualPublished.keySet());
        boolean disjoint = accounted.stream().noneMatch(skipped::contains);
        accounted.addAll(skipped);
        if (!expectedPublished.equals(actualPublished)
                || !disjoint
                || !accounted.equals(new LinkedHashSet<>(review.coverageCandidateCaseIds()))) {
            throw failed("J1_TMS_RECEIPT_COVERAGE_BINDING_INVALID");
        }
        return new PublishReceiptArtifact(
                "j1-tms-publish-receipt-v2",
                review.requirementId(), review.coverageEvidenceHash(),
                review.coverageCandidateCaseIds(), review.candidatesHash(),
                review.changeSetHash(), review.evidenceHash(), review.changeOperations(),
                review.skippedDuplicateBindings(), receipt);
    }

    private PublicationCommand publication(
            Command command,
            RequirementPublishPauseCoordinator.PauseView view,
            PreparedChangeSetSnapshot snapshot
    ) {
        if (!snapshot.changeSetHash().equals(view.changeSetHash())
                || !snapshot.changeSet().changeSetId().equals(view.changeSetId())) {
            throw failed("J1_PREPARED_CHANGE_SET_SUBSTITUTION");
        }
        return new PublicationCommand(
                view.publicationId(), command.workspaceId(), view.journeyId(), scope(command),
                snapshot.changeSet(), snapshot.changeSetHash(), snapshot.candidates(),
                RequirementPublicationKey.exact(
                        command.workspaceId(), view.journeyId(),
                        view.changeSetId(), view.changeSetHash()),
                "workspace-run:" + command.runId(), Duration.ofMinutes(5));
    }
}

final class J1WorkspaceArtifactSupport {

    static final String ZERO_HASH = "0".repeat(64);
    private static final Set<String> OUTER_FIELDS = Set.of(
            "schemaVersion", "artifactType", "summary", "value");
    private static final Map<Class<?>, ArtifactSchema> SCHEMAS = schemas();
    private static final Pattern NON_TOKEN = Pattern.compile("[^a-z0-9]+");

    private final WorkspaceJourneyContextArtifactReader contextReader;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper objectMapper;

    J1WorkspaceArtifactSupport(
            WorkspaceJourneyContextArtifactReader contextReader,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        this.contextReader = Objects.requireNonNull(contextReader, "contextReader");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.objectMapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Mono<RequirementSource> requirement(Command command) {
        WorkspaceJourneyCapabilityContracts.Authority authority = command.authority()
                .orElseThrow(() -> new SecurityException(
                        "J1_VERIFIED_REQUIREMENT_AUTHORITY_MISSING"));
        List<ContextReference> references = authority.contextReferences().stream()
                .filter(reference -> "REQUIREMENT_SNAPSHOT".equals(reference.kind()))
                .toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException(
                    "J1_VERIFIED_REQUIREMENT_REFERENCE_NOT_EXACT"));
        }
        ContextReference reference = references.getFirst();
        return contextReader.read(command, reference)
                .map(validated -> {
                    if (validated.requirement() == null) {
                        throw new SecurityException("J1_VERIFIED_REQUIREMENT_PAYLOAD_MISSING");
                    }
                    return new RequirementSource(
                            validated.requirement(), reference.artifactId(),
                            reference.contentHash());
                });
    }

    <T> Mono<T> parent(Command command, String artifactType, Class<T> type) {
        List<ParentArtifactReference> references = command.parentArtifacts().references().stream()
                .filter(reference -> artifactType.equals(reference.artifactType()))
                .toList();
        if (references.size() != 1) {
            return Mono.error(new SecurityException(
                    "J1_PARENT_ARTIFACT_NOT_EXACT:" + artifactType));
        }
        ParentArtifactReference reference = references.getFirst();
        ArtifactSchema schema = Objects.requireNonNull(SCHEMAS.get(type), "artifact schema");
        if (!schema.artifactType().equals(artifactType)) {
            return Mono.error(new SecurityException("J1_PARENT_ARTIFACT_SCHEMA_MISMATCH"));
        }
        return artifactStore.find(reference.artifactId())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J1_PARENT_ARTIFACT_MISSING:" + artifactType)))
                .map(stored -> {
                WorkspaceJourneyParentArtifactProvenance.requireExact(
                        command, reference, stored,
                        "J1_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
                    return decode(stored.payloadJson(), schema, type);
                });
    }

    private <T> T decode(String json, ArtifactSchema schema, Class<T> type) {
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject() || !fields(root).equals(OUTER_FIELDS)
                    || !"workspace-step-artifact-v1".equals(root.path("schemaVersion").asText())
                    || !schema.artifactType().equals(root.path("artifactType").asText())
                    || !root.path("summary").isTextual() || root.path("summary").asText().isBlank()
                    || !root.path("value").isObject()
                    || !fields(root.path("value")).equals(schema.fields())
                    || !schema.schemaVersion().equals(
                    root.path("value").path("schemaVersion").asText())) {
                throw new SecurityException("J1_PARENT_ARTIFACT_SHAPE_INVALID");
            }
            return objectMapper.treeToValue(root.path("value"), type);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException(
                    "J1_PARENT_ARTIFACT_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    Map<String, Object> artifacts(Object... pairs) {
        if (pairs == null || pairs.length == 0 || pairs.length % 2 != 0) {
            throw new IllegalArgumentException("artifact pairs are invalid");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            String key = Objects.toString(pairs[index], "");
            Object value = Objects.requireNonNull(pairs[index + 1], "artifact value");
            @SuppressWarnings("unchecked")
            Map<String, Object> mapped = objectMapper.convertValue(value, LinkedHashMap.class);
            if (result.put(key, mapped) != null) {
                throw new IllegalArgumentException("artifact key is duplicated: " + key);
            }
        }
        return Map.copyOf(result);
    }

    String hash(Object value) {
        try {
            return sha256(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalArgumentException("J1 evidence cannot be canonically encoded", error);
        }
    }

    String hashWithoutField(Object value, String field) {
        @SuppressWarnings("unchecked")
        Map<String, Object> material = objectMapper.convertValue(value, LinkedHashMap.class);
        if (material.remove(field) == null) {
            throw new IllegalArgumentException("J1 evidence field is missing: " + field);
        }
        return hash(material);
    }

    String coverageEvidenceHash(CoverageMatrixArtifact coverage) {
        Objects.requireNonNull(coverage, "coverage");
        if (!"j1-coverage-matrix-v2".equals(coverage.schemaVersion())) {
            throw new IllegalArgumentException("J1 coverage evidence schema is not current");
        }
        return hashWithoutField(coverage, "evidenceHash");
    }

    boolean hasValidCoverageEvidence(CoverageMatrixArtifact coverage) {
        return coverage != null
                && "j1-coverage-matrix-v2".equals(coverage.schemaVersion())
                && isHash(coverage.evidenceHash())
                && coverage.evidenceHash().equals(coverageEvidenceHash(coverage));
    }

    boolean isHash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    UUID stableUuid(Object... coordinates) {
        StringBuilder canonical = new StringBuilder("j1-deterministic-id-v1\n");
        for (Object coordinate : coordinates) {
            canonical.append(hashable(coordinate)).append('\u0000');
        }
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    String stableKey(Object... coordinates) {
        String joined = java.util.Arrays.stream(coordinates)
                .map(value -> normalize(Objects.toString(value, "")).replace(' ', '-'))
                .filter(value -> !value.isBlank())
                .reduce((left, right) -> left + "-" + right)
                .orElse("j1-test");
        String suffix = hash(List.of(coordinates)).substring(0, 12);
        String prefix = joined.length() > 95 ? joined.substring(0, 95) : joined;
        prefix = prefix.replaceAll("-+$", "");
        return (prefix.isBlank() ? "j1-test" : prefix) + "-" + suffix;
    }

    String normalize(String value) {
        String normalized = Normalizer.normalize(
                        Objects.toString(value, ""), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        return NON_TOKEN.matcher(normalized).replaceAll(" ").trim()
                .replaceAll("\\s+", " ");
    }

    Set<String> tokens(String value) {
        String normalized = normalize(value);
        return normalized.isBlank() ? Set.of()
                : Set.copyOf(List.of(normalized.split(" ")));
    }

    Map<String, Object> tmsEvidence(
            com.svedentsov.qa.tms.domain.testcase.entity.TestCase value
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", value.getId() == null ? "" : value.getId().toString());
        result.put("projectId", value.getProjectId() == null ? "" : value.getProjectId().toString());
        result.put("title", Objects.toString(value.getTitle(), ""));
        result.put("description", Objects.toString(value.getDescription(), ""));
        result.put("type", value.getType() == null ? "" : value.getType().name());
        result.put("priority", value.getPriority() == null ? "" : value.getPriority().name());
        result.put("status", value.getStatus() == null ? "" : value.getStatus().name());
        result.put("preconditions", Objects.toString(value.getPreconditions(), ""));
        Json steps = value.getStepsJson();
        result.put("steps", steps == null ? "" : steps.asString());
        result.put("expectedResult", Objects.toString(value.getExpectedResult(), ""));
        result.put("updatedAt", value.getUpdatedAt() == null ? "" : value.getUpdatedAt().toString());
        return Map.copyOf(result);
    }

    private String hashable(Object value) {
        if (value == null) {
            return "<null>";
        }
        if (value instanceof CharSequence || value instanceof Number
                || value instanceof Enum<?> || value instanceof UUID) {
            return value.toString();
        }
        return hash(value);
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static Map<Class<?>, ArtifactSchema> schemas() {
        Map<Class<?>, ArtifactSchema> result = new HashMap<>();
        result.put(RequirementSetArtifact.class, new ArtifactSchema(
                "j1.requirement-set", "j1-requirement-set-v1",
                Set.of("schemaVersion", "requirement", "sourceArtifactId", "sourceContentHash")));
        result.put(ClarificationArtifact.class, new ArtifactSchema(
                "j1.clarification-decision", "j1-clarification-decision-v1",
                Set.of("schemaVersion", "requirementId", "decision", "questions",
                        "ruleSetVersion", "evidenceHash")));
        result.put(RiskModelArtifact.class, new ArtifactSchema(
                "j1.risk-model", "j1-risk-model-v1",
                Set.of("schemaVersion", "requirementId", "risks", "ruleSetVersion", "evidenceHash")));
        result.put(CoverageMatrixArtifact.class, new ArtifactSchema(
                "j1.coverage-matrix", "j1-coverage-matrix-v2",
                Set.of("schemaVersion", "requirementId", "risks", "plan", "rows", "evidenceHash")));
        result.put(DraftChangeSetArtifact.class, new ArtifactSchema(
                "j1.test-case-change-set", "j1-test-case-change-set-v1",
                Set.of("schemaVersion", "requirementId", "candidates", "generatorVersion",
                        "candidatesHash")));
        result.put(ReviewArtifact.class, new ArtifactSchema(
                "j1.review-and-dedup", "j1-review-and-dedup-v2",
                Set.of("schemaVersion", "requirementId", "coverageEvidenceHash",
                        "coverageCandidateCaseIds", "journeyId", "changeSetId", "changeSetHash",
                        "candidatesHash", "changeOperations", "skippedDuplicateBindings",
                        "pauseId", "publicationId", "publishStepId",
                        "publishTaskId", "initialApprovalId", "initialApprovalExpiresAt",
                        "duplicateScan", "qualityReviews", "projectCaseCount", "evidenceHash")));
        result.put(PublishReceiptArtifact.class, new ArtifactSchema(
                "j1.tms-publish-receipt", "j1-tms-publish-receipt-v2",
                Set.of("schemaVersion", "requirementId", "coverageEvidenceHash",
                        "coverageCandidateCaseIds", "candidatesHash", "changeSetHash",
                        "reviewEvidenceHash", "changeOperations", "skippedDuplicateBindings",
                        "receipt")));
        return Map.copyOf(result);
    }

    private record ArtifactSchema(
            String artifactType,
            String schemaVersion,
            Set<String> fields
    ) {
    }
}

record RequirementSource(
        Requirement requirement,
        UUID sourceArtifactId,
        String sourceContentHash
) {
}

record RequirementSetArtifact(
        String schemaVersion,
        Requirement requirement,
        UUID sourceArtifactId,
        String sourceContentHash
) {
}

record ClarificationArtifact(
        String schemaVersion,
        UUID requirementId,
        String decision,
        List<String> questions,
        String ruleSetVersion,
        String evidenceHash
) {
}

record RiskModelArtifact(
        String schemaVersion,
        UUID requirementId,
        List<Risk> risks,
        String ruleSetVersion,
        String evidenceHash
) {
}

record CoverageRow(
        CoverageTargetType targetType,
        String referenceId,
        List<UUID> candidateCaseIds
) {
    CoverageRow {
        candidateCaseIds = List.copyOf(candidateCaseIds);
    }
}

record CoverageMatrixArtifact(
        String schemaVersion,
        UUID requirementId,
        List<Risk> risks,
        TestPlan plan,
        List<CoverageRow> rows,
        String evidenceHash
) {
    CoverageMatrixArtifact {
        risks = List.copyOf(risks);
        rows = List.copyOf(rows);
    }

    CoverageMatrixArtifact withEvidenceHash(String value) {
        return new CoverageMatrixArtifact(
                schemaVersion, requirementId, risks, plan, rows, value);
    }
}

record DraftChangeSetArtifact(
        String schemaVersion,
        UUID requirementId,
        List<TestCase> candidates,
        String generatorVersion,
        String candidatesHash
) {
}

record ReviewArtifact(
        String schemaVersion,
        UUID requirementId,
        String coverageEvidenceHash,
        List<UUID> coverageCandidateCaseIds,
        UUID journeyId,
        UUID changeSetId,
        String changeSetHash,
        String candidatesHash,
        List<ChangeOperation> changeOperations,
        List<SkippedDuplicateBinding> skippedDuplicateBindings,
        UUID pauseId,
        UUID publicationId,
        UUID publishStepId,
        UUID publishTaskId,
        UUID initialApprovalId,
        Instant initialApprovalExpiresAt,
        DuplicateScan duplicateScan,
        List<QualityReview> qualityReviews,
        int projectCaseCount,
        String evidenceHash
) {
    ReviewArtifact {
        coverageCandidateCaseIds = List.copyOf(coverageCandidateCaseIds);
        changeOperations = List.copyOf(changeOperations);
        skippedDuplicateBindings = List.copyOf(skippedDuplicateBindings);
        qualityReviews = List.copyOf(qualityReviews);
    }

    ReviewArtifact withEvidenceHash(String value) {
        return new ReviewArtifact(
                schemaVersion, requirementId, coverageEvidenceHash, coverageCandidateCaseIds,
                journeyId, changeSetId, changeSetHash, candidatesHash,
                changeOperations, skippedDuplicateBindings,
                pauseId, publicationId, publishStepId, publishTaskId,
                initialApprovalId, initialApprovalExpiresAt, duplicateScan,
                qualityReviews, projectCaseCount, value);
    }
}

record SkippedDuplicateBinding(
        UUID candidateCaseId,
        UUID existingTmsCaseId,
        UUID existingTmsProjectId,
        String duplicateFindingEvidenceHash,
        String existingTmsCaseEvidenceHash
) {
}

record PublishReceiptArtifact(
        String schemaVersion,
        UUID requirementId,
        String coverageEvidenceHash,
        List<UUID> coverageCandidateCaseIds,
        String candidatesHash,
        String changeSetHash,
        String reviewEvidenceHash,
        List<ChangeOperation> changeOperations,
        List<SkippedDuplicateBinding> skippedDuplicateBindings,
        PublicationReceipt receipt
) {
    PublishReceiptArtifact {
        coverageCandidateCaseIds = List.copyOf(coverageCandidateCaseIds);
        changeOperations = List.copyOf(changeOperations);
        skippedDuplicateBindings = List.copyOf(skippedDuplicateBindings);
    }
}
