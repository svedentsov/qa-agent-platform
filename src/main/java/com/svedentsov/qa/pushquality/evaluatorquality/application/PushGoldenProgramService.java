package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

@Service
public final class PushGoldenProgramService {

    private static final String ACTIVE_DATASET_REPLACEMENT_BLOCKER =
        "GOLDEN_ACTIVE_DATASET_REPLACEMENT_REQUIRED";

    private static final SamplePolicy DEFAULT_SAMPLE_POLICY = new SamplePolicy(
        120, 60, 600, 60, 60, 20, 0.80, 0.05
    );

    private static final Set<String> FALSE_POSITIVE_SENSITIVE = Set.of(
        "TOV_PERSONALIZATION_CONFIDENCE"
    );
    private static final Set<String> FALSE_NEGATIVE_FAMILIES = Set.of(
        "ALCOHOL", "ETHICS", "HEALTH", "PRIVACY"
    );

    public record Blocker(
        String code,
        String message,
        List<String> evaluatorCodes
    ) {
        public Blocker {
            evaluatorCodes = evaluatorCodes == null
                ? List.of() : List.copyOf(evaluatorCodes);
        }
    }

    public record EvaluatorPreflight(
        String evaluatorCode,
        String label,
        String familyCode,
        UUID currentVersionId,
        int currentVersionNumber,
        UUID productionVersionId,
        Integer productionVersionNumber,
        String contentDigest,
        String promptDigest,
        String missingContextOutcome,
        JsonNode profileBinding,
        boolean profileBindingExact,
        boolean publishedPolicyAvailable,
        int existingAdjudicatedItems,
        int plannedTargetItems,
        int requiredNewItems,
        String systemRiskRecommendation
    ) {
    }

    public record SamplePolicy(
        int initialTargetPerEvaluator,
        int targetIncrement,
        int maximumTargetPerEvaluator,
        int minimumOraclePositive,
        int minimumOracleNegative,
        int minimumSliceSize,
        double minimumAgreementAlpha,
        double maximumAgreementCiHalfWidth
    ) {
    }

    public record ParticipantAssignment(
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason
    ) {
    }

    public record RiskDecision(
        String evaluatorCode,
        String qaRiskMode,
        String rationale
    ) {
    }

    public record GoldenPreflight(
        String status,
        String draftStatus,
        Instant generatedAt,
        PushGoldenProgramPort.ProfilePublication profile,
        String activeCatalogDigest,
        int activeLlmEvaluatorCount,
        int exactProfileBindingCount,
        int publishedPolicyCount,
        SamplePolicy samplePolicy,
        PushGoldenProgramPort.ParticipantReadiness participants,
        PushGoldenProgramPort.ExistingEvidence existingEvidence,
        List<EvaluatorPreflight> evaluators,
        List<Blocker> blockers,
        List<Blocker> draftBlockers
    ) {
        public GoldenPreflight {
            evaluators = List.copyOf(evaluators);
            blockers = List.copyOf(blockers);
            draftBlockers = List.copyOf(draftBlockers);
        }
    }

    private record GoldenContext(
        PushGoldenProgramPort.ProfilePublication profile,
        List<PushGoldenProgramPort.EvaluatorCandidate> candidates,
        GoldenPreflight preflight
    ) {
        private GoldenContext {
            candidates = List.copyOf(candidates);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenProgramPort programs;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenProgramService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenProgramPort programs,
        ObjectMapper mapper
    ) {
        this(projects, permissions, programs, mapper, Clock.systemUTC());
    }

    PushGoldenProgramService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenProgramPort programs,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.programs = Objects.requireNonNull(programs, "programs");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<GoldenPreflight> preflight(
        UUID projectId,
        UUID profilePublicationId
    ) {
        if (profilePublicationId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(load(projectId, profilePublicationId))
            .map(GoldenContext::preflight);
    }

    public Mono<List<PushGoldenProgramPort.EligibleParticipant>>
    eligibleParticipants(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_GOLDEN_CURATE
            ).then(programs.listEligibleParticipants(
                projectId, actorUserId(identity)
            ).collectList()));
    }

    public Mono<PushGoldenProgramPort.DraftProgram> createDraft(
        UUID projectId,
        UUID profilePublicationId,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (profilePublicationId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> load(projectId, profilePublicationId)
                .flatMap(context -> {
                    if (hasNonReplayableDraftBlockers(
                        context.preflight().draftBlockers()
                    )) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT, "GOLDEN_DRAFT_PREFLIGHT_BLOCKED"
                        ));
                    }
                    return programs.createDraft(command(
                        projectId, context, identity, key, correlationId,
                        null, 0
                    )).switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DRAFT_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                    )));
                }));
    }

    public Mono<PushGoldenProgramPort.DraftProgram> createSuccessorDraft(
        UUID projectId,
        UUID predecessorProgramId,
        long expectedPredecessorRevision,
        UUID profilePublicationId,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (predecessorProgramId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PREDECESSOR_PROGRAM_NOT_FOUND"
            ));
        }
        if (expectedPredecessorRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PREDECESSOR_REVISION_INVALID"
            ));
        }
        if (profilePublicationId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> load(projectId, profilePublicationId)
                .flatMap(context -> {
                    if (hasNonReplayableDraftBlockers(
                        context.preflight().draftBlockers()
                    )) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT, "GOLDEN_DRAFT_PREFLIGHT_BLOCKED"
                        ));
                    }
                    if (!hasActiveDatasetReplacementBlocker(
                        context.preflight().draftBlockers()
                    )) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_SUCCESSOR_PREDECESSOR_NOT_ACTIVE"
                        ));
                    }
                    PushGoldenProgramPort.CreateDraft successor = command(
                        projectId, context, identity, key, correlationId,
                        predecessorProgramId, expectedPredecessorRevision
                    );
                    return programs.createSuccessorDraft(
                        new PushGoldenProgramPort.CreateSuccessorDraft(
                            successor, predecessorProgramId,
                            expectedPredecessorRevision
                        )
                    ).switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_SUCCESSOR_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                    )));
                }));
    }

    public Mono<PushGoldenProgramPort.ParticipantConfiguration>
    assignParticipants(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        List<ParticipantAssignment> participants,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireProgramRevision(programId, expectedProgramRevision);
        List<ParticipantAssignment> validated = validateParticipants(
            participants
        );
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> {
                UUID actorUserId = actorUserId(identity);
                String actor = actor(identity);
                List<PushGoldenProgramPort.RegistryParticipant> assignments =
                    validated.stream()
                        .sorted(Comparator.comparing(
                            ParticipantAssignment::role
                        ))
                        .map(value -> new PushGoldenProgramPort
                            .RegistryParticipant(
                            UUID.randomUUID(), value.membershipId(),
                            value.userId(), value.role(),
                            value.assignmentReason().trim()
                        ))
                        .toList();
                Map<String, Object> request = new LinkedHashMap<>();
                request.put("schemaVersion",
                    "push-quality-golden-participant-assignment-v1");
                request.put("projectId", projectId);
                request.put("programId", programId);
                request.put("expectedProgramRevision",
                    expectedProgramRevision);
                request.put("participants", assignments.stream().map(value ->
                    Map.of(
                        "membershipId", value.membershipId(),
                        "userId", value.userId(),
                        "role", value.role(),
                        "assignmentReason", value.assignmentReason()
                    )).toList());
                return programs.assignParticipants(
                    new PushGoldenProgramPort.AssignParticipants(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision, actor, actorUserId,
                        PushEvaluatorQualityPolicyService.sha256Text(key),
                        canonicalizer.sha256(request),
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        clock.instant(), assignments
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_PARTICIPANT_ASSIGNMENT_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                )));
            });
    }

    public Mono<PushGoldenProgramPort.RiskConfiguration>
    approveRiskDecisions(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        List<RiskDecision> decisions,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireProgramRevision(programId, expectedProgramRevision);
        List<RiskDecision> validated = validateRiskDecisions(decisions);
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_EVALUATOR_APPROVE
            ).thenReturn(identity))
            .flatMap(identity -> {
                UUID actorUserId = actorUserId(identity);
                String actor = actor(identity);
                List<PushGoldenProgramPort.RegistryRiskDecision> risks =
                    validated.stream()
                        .sorted(Comparator.comparing(
                            RiskDecision::evaluatorCode
                        ))
                        .map(value -> new PushGoldenProgramPort
                            .RegistryRiskDecision(
                            value.evaluatorCode(), value.qaRiskMode(),
                            value.rationale().trim()
                        ))
                        .toList();
                Map<String, Object> request = new LinkedHashMap<>();
                request.put("schemaVersion",
                    "push-quality-golden-risk-approval-v1");
                request.put("projectId", projectId);
                request.put("programId", programId);
                request.put("expectedProgramRevision",
                    expectedProgramRevision);
                request.put("qaLeadUserId", actorUserId);
                request.put("riskDecisions", risks.stream().map(value ->
                    Map.of(
                        "evaluatorCode", value.evaluatorCode(),
                        "qaRiskMode", value.qaRiskMode(),
                        "rationale", value.rationale()
                    )).toList());
                return programs.approveRiskDecisions(
                    new PushGoldenProgramPort.ApproveRiskDecisions(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision, actor, actorUserId,
                        PushEvaluatorQualityPolicyService.sha256Text(key),
                        canonicalizer.sha256(request),
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        clock.instant(), risks
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_RISK_APPROVAL_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                )));
            });
    }

    public Mono<PushGoldenProgramPort.RegistryProgram> freezeRegistry(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireProgramRevision(programId, expectedProgramRevision);
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> {
                UUID actorUserId = actorUserId(identity);
                String actor = actor(identity);
                Instant now = clock.instant();
                Map<String, Object> request = Map.of(
                    "schemaVersion", "push-quality-golden-registry-freeze-v1",
                    "projectId", projectId,
                    "programId", programId,
                    "expectedProgramRevision", expectedProgramRevision,
                    "actorUserId", actorUserId
                );
                return programs.freezeRegistry(
                    new PushGoldenProgramPort.FreezeRegistry(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision, actor, actorUserId,
                        PushEvaluatorQualityPolicyService.sha256Text(key),
                        canonicalizer.sha256(request),
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        now, now
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_REGISTRY_FREEZE_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                )));
            });
    }


    private Mono<GoldenContext> load(
        UUID projectId,
        UUID profilePublicationId
    ) {
        return programs.findPublication(projectId, profilePublicationId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            )))
            .flatMap(profile -> Mono.zip(
                programs.listActiveLlmEvaluators(
                    projectId, profilePublicationId
                ).collectList(),
                programs.participantReadiness(projectId),
                programs.existingEvidence(projectId, profilePublicationId)
            ).map(parts -> new GoldenContext(
                profile,
                parts.getT1(),
                assemble(profile, parts.getT1(), parts.getT2(), parts.getT3())
            )));
    }

    private GoldenPreflight assemble(
        PushGoldenProgramPort.ProfilePublication profile,
        List<PushGoldenProgramPort.EvaluatorCandidate> candidates,
        PushGoldenProgramPort.ParticipantReadiness participants,
        PushGoldenProgramPort.ExistingEvidence evidence
    ) {
        List<EvaluatorPreflight> evaluators = candidates.stream()
            .map(candidate -> evaluator(profile, candidate))
            .toList();
        List<Blocker> draftBlockers = draftBlockers(evaluators, evidence);
        List<Blocker> blockers = blockers(
            draftBlockers, participants, evidence
        );
        return new GoldenPreflight(
            blockers.isEmpty() ? "READY_TO_CREATE" : "BLOCKED",
            draftBlockers.isEmpty() ? "READY_TO_CREATE" : "BLOCKED",
            Instant.now(clock), profile, catalogDigest(candidates),
            evaluators.size(),
            (int) evaluators.stream().filter(
                EvaluatorPreflight::profileBindingExact
            ).count(),
            (int) evaluators.stream().filter(
                EvaluatorPreflight::publishedPolicyAvailable
            ).count(),
            DEFAULT_SAMPLE_POLICY,
            participants, evidence, evaluators, blockers, draftBlockers
        );
    }

    private static EvaluatorPreflight evaluator(
        PushGoldenProgramPort.ProfilePublication profile,
        PushGoldenProgramPort.EvaluatorCandidate candidate
    ) {
        boolean exact = candidate.productionVersionId() != null
            && candidate.profileBinding() != null
            && candidate.productionVersionId().toString().equals(
            candidate.profileBinding().path("evaluatorVersionId").asText()
        );
        return new EvaluatorPreflight(
            candidate.evaluatorCode(), candidate.label(), candidate.familyCode(),
            candidate.currentVersionId(), candidate.currentVersionNumber(),
            candidate.productionVersionId(), candidate.productionVersionNumber(),
            candidate.contentDigest(), candidate.promptDigest(),
            candidate.missingContextOutcome(), candidate.profileBinding(), exact,
            candidate.publishedPolicyAvailable(),
            candidate.existingAdjudicatedItems(),
            DEFAULT_SAMPLE_POLICY.initialTargetPerEvaluator(),
            DEFAULT_SAMPLE_POLICY.initialTargetPerEvaluator(),
            risk(candidate)
        );
    }

    private static List<Blocker> draftBlockers(
        List<EvaluatorPreflight> evaluators,
        PushGoldenProgramPort.ExistingEvidence evidence
    ) {
        List<Blocker> blockers = new ArrayList<>();
        if (evaluators.isEmpty()) {
            blockers.add(new Blocker(
                "ACTIVE_LLM_CATALOG_EMPTY",
                "Не найдены активные LLM-проверки.", List.of()
            ));
        }
        addEvaluatorBlocker(
            blockers, "ACTIVE_PRODUCTION_VERSION_MISSING",
            "У активных LLM-проверок отсутствует рабочая версия.",
            evaluators.stream().filter(value -> value.productionVersionId() == null)
                .map(EvaluatorPreflight::evaluatorCode).toList()
        );
        addEvaluatorBlocker(
            blockers, "PROFILE_EVALUATOR_VERSION_DRIFT",
            "Профиль не привязан к точной рабочей версии проверки.",
            evaluators.stream().filter(value -> !value.profileBindingExact())
                .map(EvaluatorPreflight::evaluatorCode).toList()
        );
        addEvaluatorBlocker(
            blockers, "GOLDEN_QUALITY_POLICY_MISSING",
            "Для проверки ещё не опубликована статистическая политика качества.",
            evaluators.stream().filter(
                value -> !value.publishedPolicyAvailable()
            ).map(EvaluatorPreflight::evaluatorCode).toList()
        );
        if (evidence.activeGoldenDatasetCount() > 0) {
            blockers.add(new Blocker(
                ACTIVE_DATASET_REPLACEMENT_BLOCKER,
                "Для проверок уже существуют активные Golden-наборы. "
                    + "Повторите исходную идемпотентную команду либо "
                    + "используйте отдельную атомарную операцию замены.",
                List.of()
            ));
        }
        return List.copyOf(blockers);
    }

    private static boolean hasNonReplayableDraftBlockers(
        List<Blocker> blockers
    ) {
        return blockers.stream().anyMatch(blocker ->
            !ACTIVE_DATASET_REPLACEMENT_BLOCKER.equals(blocker.code())
        );
    }

    private static boolean hasActiveDatasetReplacementBlocker(
        List<Blocker> blockers
    ) {
        return blockers.stream().anyMatch(blocker ->
            ACTIVE_DATASET_REPLACEMENT_BLOCKER.equals(blocker.code())
        );
    }

    private static List<Blocker> participantBlockers(
        PushGoldenProgramPort.ParticipantReadiness participants
    ) {
        List<Blocker> blockers = new ArrayList<>();
        if (participants.activeHumanMembers() < 5) {
            blockers.add(new Blocker(
                "FIVE_DISTINCT_HUMANS_REQUIRED",
                "Нужны пять разных активных участников проекта: два разметчика, арбитр, QA-лид и независимый куратор.",
                List.of()
            ));
        }
        if (!participants.distinctWorkflowTeamAvailable()) {
            blockers.add(new Blocker(
                "DISTINCT_ROLE_CAPABLE_TEAM_REQUIRED",
                "Нужны четыре разных участника, которых можно одновременно назначить двумя разметчиками, арбитром и QA-лидом.",
                List.of()
            ));
        }
        if (!participants.independentCuratorAvailable()) {
            blockers.add(new Blocker(
                "INDEPENDENT_GOLDEN_CURATOR_REQUIRED",
                "Нужен отдельный куратор Golden-набора, который не входит в четыре роли разметки и решения.",
                List.of()
            ));
        }
        if (participants.annotators() < 2) {
            blockers.add(new Blocker(
                "TWO_INDEPENDENT_ANNOTATORS_REQUIRED",
                "Нужны как минимум два участника с правом независимой разметки.",
                List.of()
            ));
        }
        if (participants.adjudicators() < 1) {
            blockers.add(new Blocker(
                "ADJUDICATOR_REQUIRED",
                "Нужен отдельный участник с правом разрешать расхождения.",
                List.of()
            ));
        }
        if (participants.qaLeads() < 1) {
            blockers.add(new Blocker(
                "QA_LEAD_REQUIRED",
                "Нужен QA-лид с правом финального решения.", List.of()
            ));
        }
        if (participants.goldenCurators() < 1) {
            blockers.add(new Blocker(
                "GOLDEN_CURATOR_REQUIRED",
                "Нужен участник с правом подготовки и публикации Golden-набора.",
                List.of()
            ));
        }
        return List.copyOf(blockers);
    }

    private static List<Blocker> blockers(
        List<Blocker> draftBlockers,
        PushGoldenProgramPort.ParticipantReadiness participants,
        PushGoldenProgramPort.ExistingEvidence evidence
    ) {
        List<Blocker> blockers = new ArrayList<>(draftBlockers);
        blockers.addAll(participantBlockers(participants));
        if (evidence.latestProgramId() == null
            || !Set.of(
            "CORPUS_FROZEN", "LABELING", "READY_TO_PUBLISH", "PUBLISHED"
        ).contains(evidence.latestProgramStatus())) {
            blockers.add(new Blocker(
                "INDEPENDENT_GOLDEN_CORPUS_REQUIRED",
                "Новый независимый корпус ещё не создан и не проверен на пересечения.",
                List.of()
            ));
        }
        return List.copyOf(blockers);
    }

    private PushGoldenProgramPort.CreateDraft command(
        UUID projectId,
        GoldenContext context,
        PushActor identity,
        String idempotencyKey,
        UUID correlationId,
        UUID predecessorProgramId,
        long expectedPredecessorRevision
    ) {
        String actor = actor(identity);
        Instant now = clock.instant();
        List<PushGoldenProgramPort.DraftEvaluatorPlan> plans =
            context.candidates().stream()
                .sorted(Comparator.comparing(
                    PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
                ))
                .map(candidate -> new PushGoldenProgramPort.DraftEvaluatorPlan(
                    UUID.randomUUID(), candidate.evaluatorCode(),
                    candidate.productionVersionId(),
                    candidate.productionVersionNumber(),
                    candidate.contentDigest(), candidate.promptDigest(),
                    candidate.profileBinding(), risk(candidate),
                    candidate.publishedPolicyVersionId(),
                    DEFAULT_SAMPLE_POLICY.initialTargetPerEvaluator(),
                    DEFAULT_SAMPLE_POLICY.initialTargetPerEvaluator(),
                    DEFAULT_SAMPLE_POLICY.maximumTargetPerEvaluator()
                ))
                .toList();
        String activeCatalogDigest = context.preflight().activeCatalogDigest();
        String requestFingerprint = canonicalizer.sha256(
            requestFingerprint(projectId, context.profile(),
                activeCatalogDigest, plans, predecessorProgramId,
                expectedPredecessorRevision)
        );
        return new PushGoldenProgramPort.CreateDraft(
            UUID.randomUUID(), UUID.randomUUID(), projectId,
            context.profile(), activeCatalogDigest, requestFingerprint,
            PushEvaluatorQualityPolicyService.sha256Text(idempotencyKey),
            actor, correlationId == null ? UUID.randomUUID() : correlationId,
            now, DEFAULT_SAMPLE_POLICY.targetIncrement(),
            DEFAULT_SAMPLE_POLICY.minimumOraclePositive(),
            DEFAULT_SAMPLE_POLICY.minimumOracleNegative(),
            DEFAULT_SAMPLE_POLICY.minimumSliceSize(),
            DEFAULT_SAMPLE_POLICY.minimumAgreementAlpha(),
            DEFAULT_SAMPLE_POLICY.maximumAgreementCiHalfWidth(),
            "PER_EVALUATOR_V1", plans
        );
    }

    private static Map<String, Object> requestFingerprint(
        UUID projectId,
        PushGoldenProgramPort.ProfilePublication profile,
        String activeCatalogDigest,
        List<PushGoldenProgramPort.DraftEvaluatorPlan> plans,
        UUID predecessorProgramId,
        long expectedPredecessorRevision
    ) {
        List<Map<String, Object>> evaluatorPlans = plans.stream()
            .map(plan -> {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("evaluatorCode", plan.evaluatorCode());
                value.put("evaluatorVersionId", plan.evaluatorVersionId());
                value.put("evaluatorVersionNumber",
                    plan.evaluatorVersionNumber());
                value.put("contentDigest", plan.contentDigest());
                value.put("promptDigest", plan.promptDigest());
                value.put("profileBinding", plan.profileBindingSnapshot());
                value.put("systemRiskMode", plan.systemRiskMode());
                value.put("policyVersionId", plan.policyVersionId());
                value.put("initialTarget", plan.initialTarget());
                value.put("maximumTarget", plan.maximumTarget());
                return Map.copyOf(value);
            }).toList();
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("schemaVersion", "push-quality-golden-draft-command-v2");
        value.put("workflowModel", "PER_EVALUATOR_V1");
        value.put("projectId", projectId);
        value.put("profilePublicationId", profile.id());
        value.put("profileId", profile.profileId());
        value.put("profileVersion", profile.profileVersion());
        value.put("executionPlanDigest", profile.executionPlanDigest());
        value.put("activeCatalogDigest", activeCatalogDigest);
        value.put("samplePolicy", DEFAULT_SAMPLE_POLICY);
        value.put("evaluatorPlans", evaluatorPlans);
        if (predecessorProgramId != null) {
            value.put("predecessorProgramId", predecessorProgramId);
            value.put(
                "expectedPredecessorRevision", expectedPredecessorRevision
            );
        }
        return Map.copyOf(value);
    }

    private static void requireProgramRevision(
        UUID programId,
        long expectedProgramRevision
    ) {
        if (programId == null) {
            throw new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            );
        }
        if (expectedProgramRevision < 1) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            );
        }
    }

    private static List<ParticipantAssignment> validateParticipants(
        List<ParticipantAssignment> participants
    ) {
        if (participants == null || participants.size() != 4) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_EXACT_FOUR_PARTICIPANTS_REQUIRED"
            );
        }
        Set<String> requiredRoles = Set.of(
            "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD"
        );
        Set<String> roles = participants.stream()
            .filter(Objects::nonNull)
            .map(ParticipantAssignment::role)
            .filter(Objects::nonNull)
            .map(String::trim)
            .collect(java.util.stream.Collectors.toSet());
        long users = participants.stream().filter(Objects::nonNull)
            .map(ParticipantAssignment::userId)
            .filter(Objects::nonNull).distinct().count();
        long memberships = participants.stream().filter(Objects::nonNull)
            .map(ParticipantAssignment::membershipId)
            .filter(Objects::nonNull).distinct().count();
        boolean reasonsValid = participants.stream().allMatch(value ->
            value != null && value.assignmentReason() != null
                && !value.assignmentReason().isBlank()
                && value.assignmentReason().trim().length() <= 500
                && value.userId() != null && value.membershipId() != null
        );
        if (!roles.equals(requiredRoles) || users != 4
            || memberships != 4 || !reasonsValid) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PARTICIPANT_ROSTER_INVALID"
            );
        }
        return List.copyOf(participants);
    }

    private static List<RiskDecision> validateRiskDecisions(
        List<RiskDecision> decisions
    ) {
        if (decisions == null || decisions.isEmpty()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RISK_DECISIONS_REQUIRED"
            );
        }
        Set<String> modes = Set.of(
            "BALANCED", "FN_SENSITIVE", "FP_SENSITIVE"
        );
        boolean valid = decisions.stream().allMatch(value ->
            value != null && value.evaluatorCode() != null
                && value.evaluatorCode().matches("^[A-Z][A-Z0-9_]{1,119}$")
                && value.qaRiskMode() != null
                && modes.contains(value.qaRiskMode())
                && value.rationale() != null
                && !value.rationale().isBlank()
                && value.rationale().trim().length() <= 2000
        );
        long distinct = decisions.stream().filter(Objects::nonNull)
            .map(RiskDecision::evaluatorCode)
            .filter(Objects::nonNull).distinct().count();
        if (!valid || distinct != decisions.size()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RISK_DECISIONS_INVALID"
            );
        }
        return List.copyOf(decisions);
    }

    private static String idempotencyKey(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() < 16 || result.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return result;
    }

    private static String actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username().orElse(null) : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static UUID actorUserId(PushActor identity) {
        String value = actor(identity);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"
            );
        }
    }

    private static void addEvaluatorBlocker(
        List<Blocker> target,
        String code,
        String message,
        List<String> evaluatorCodes
    ) {
        if (!evaluatorCodes.isEmpty()) {
            target.add(new Blocker(code, message, evaluatorCodes));
        }
    }

    static String risk(
        PushGoldenProgramPort.EvaluatorCandidate candidate
    ) {
        if (FALSE_POSITIVE_SENSITIVE.contains(candidate.evaluatorCode())) {
            return "FP_SENSITIVE";
        }
        if (FALSE_NEGATIVE_FAMILIES.contains(
            candidate.familyCode().toUpperCase(Locale.ROOT)
        ) || candidate.evaluatorCode().contains("SENSITIVE_INFERENCE")) {
            return "FN_SENSITIVE";
        }
        return "BALANCED";
    }

    static String catalogDigest(
        List<PushGoldenProgramPort.EvaluatorCandidate> candidates
    ) {
        String canonical = candidates.stream()
            .sorted(java.util.Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            ))
            .map(value -> value.evaluatorCode() + ":"
                + nullable(value.productionVersionId()) + ":"
                + nullable(value.productionVersionNumber()) + ":"
                + nullable(value.contentDigest()) + ":"
                + nullable(value.promptDigest()))
            .collect(java.util.stream.Collectors.joining("|"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String nullable(Object value) {
        return value == null ? "MISSING" : value.toString();
    }
}
