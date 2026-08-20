package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CreateComparison;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CostEstimateStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.EvidenceResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunIdentity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PolicyResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PreflightRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.RateCardResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedPreflight;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.StoredComparison;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceRevisionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

@Service
public final class PushEvaluatorQualityComparisonService {

    private static final Duration PREFLIGHT_TTL = Duration.ofMinutes(15);
    private static final String CONTRACT_VERSION =
        "push-evaluator-quality-preflight-v1";

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityComparisonPort comparisons;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualityStatistics statistics;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityComparisonService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityComparisonPort comparisons,
        ObjectMapper mapper
    ) {
        this(projects, permissions, comparisons, mapper, Clock.systemUTC());
    }

    PushEvaluatorQualityComparisonService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityComparisonPort comparisons,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.comparisons = Objects.requireNonNull(comparisons, "comparisons");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.statistics = new PushEvaluatorQualityStatistics();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ResolvedPreflight> preflight(
        UUID projectId,
        String evaluatorCode,
        PreflightRequest request
    ) {
        String evaluator = evaluator(evaluatorCode);
        validateSelectorShape(request);
        PreflightRequest normalized = normalizeManualRunSelector(request);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)
                .thenReturn(identity))
            .flatMap(identity -> resolve(
                projectId, evaluator, actor(identity), normalized
            ))
            .flatMap(comparisons::savePreflight);
    }

    public Mono<StoredComparison> create(
        UUID projectId,
        String evaluatorCode,
        UUID preflightId,
        String idempotencyKey,
        UUID correlationId
    ) {
        String evaluator = evaluator(evaluatorCode);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)
                .thenReturn(identity))
            .flatMap(identity -> {
                Instant now = Instant.now(clock);
                String actor = actor(identity);
                return comparisons.findPreflight(
                        projectId, evaluator, preflightId, actor, now
                    )
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "EVALUATOR_QUALITY_PREFLIGHT_NOT_FOUND_OR_EXPIRED"
                    )))
                    .flatMap(preflight -> {
                        if (!preflight.eligible()) {
                            return Mono.error(new PushQualityFailure(
                                UNPROCESSABLE_ENTITY,
                                "EVALUATOR_QUALITY_PREFLIGHT_INELIGIBLE: "
                                    + String.join(",", preflight.reasonCodes())
                            ));
                        }
                        String requestHash = canonicalizer.sha256(Map.of(
                            "command", "CREATE_COMPARISON",
                            "preflightId", preflight.preflightId(),
                            "resolvedHash", preflight.resolvedHash()
                        ));
                        return comparisons.create(new CreateComparison(
                                UUID.randomUUID(), preflight,
                                PushEvaluatorQualityPolicyService.sha256Text(
                                    requireIdempotencyKey(idempotencyKey)
                                ), requestHash,
                                correlationId == null ? UUID.randomUUID() : correlationId,
                                now
                            ))
                            .switchIfEmpty(Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "COMPARISON_CREATE_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                            )));
                    });
            });
    }

    private Mono<ResolvedPreflight> resolve(
        UUID projectId,
        String evaluator,
        String actor,
        PreflightRequest request
    ) {
        Mono<EvaluatorVersionRef> candidate = comparisons.findVersion(
                evaluator, request.candidateVersionId()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "CANDIDATE_EVALUATOR_VERSION_NOT_FOUND"
            )));
        Mono<PolicyResolution> policy = comparisons.findPolicy(
                projectId, evaluator, request.policyVersionId()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "EVALUATOR_QUALITY_POLICY_NOT_FOUND"
            )));
        Mono<EvidenceResolution> golden = comparisons.findEvidence(
                projectId, request.goldenRevisionId()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_EVIDENCE_REVISION_NOT_FOUND"
            )));
        Mono<EvidenceResolution> production = comparisons.findEvidence(
                projectId, request.productionRevisionId()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "PRODUCTION_EVIDENCE_REVISION_NOT_FOUND"
            )));
        Mono<Optional<EvaluatorVersionRef>> selectedBaseline =
            request.type() == ComparisonType.PAIR
                ? comparisons.findBaseline(
                        projectId, evaluator, request.baselineMode(),
                        manualRun(request)
                    )
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty())
                : Mono.just(Optional.empty());
        Mono<Optional<EvaluatorVersionRef>> existingApproved =
            comparisons.findBaseline(
                    projectId, evaluator, BaselineMode.PREVIOUS_APPROVED, null
                )
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        Instant resolvedAt = Instant.now(clock);
        return Mono.zip(
                candidate, policy, golden, production,
                comparisons.baselineHeadRevision(projectId, evaluator)
                    .defaultIfEmpty(0L),
                selectedBaseline, existingApproved,
                comparisons.findProfilePublication(projectId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "EVALUATOR_PROFILE_PUBLICATION_NOT_FOUND"
                    )))
            )
            .flatMap(parts -> comparisons.findRateCard(
                    projectId, parts.getT8(), evaluator,
                    parts.getT1().versionId(), resolvedAt
                )
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .map(rateCard -> buildPreflight(
                    projectId, evaluator, actor, request,
                    parts.getT1(), parts.getT2(), parts.getT3(), parts.getT4(),
                    parts.getT5(), parts.getT6(), parts.getT7(), parts.getT8(),
                    rateCard, resolvedAt
                )));
    }

    private ResolvedPreflight buildPreflight(
        UUID projectId,
        String evaluator,
        String actor,
        PreflightRequest request,
        EvaluatorVersionRef candidate,
        PolicyResolution policy,
        EvidenceResolution golden,
        EvidenceResolution production,
        long baselineHeadRevision,
        Optional<EvaluatorVersionRef> selectedBaseline,
        Optional<EvaluatorVersionRef> existingApproved,
        UUID profilePublicationId,
        Optional<RateCardResolution> rateCard,
        Instant created
    ) {
        List<String> reasons = new ArrayList<>();
        EvaluatorVersionRef baseline = selectedBaseline.orElse(null);
        if (!policy.published()) reasons.add("POLICY_NOT_PUBLISHED");
        if (policy.taskType() != TaskType.BINARY) {
            reasons.add("POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED");
        }
        if (request.type() == ComparisonType.PAIR && baseline == null) {
            reasons.add("BASELINE_NOT_RESOLVED");
        }
        if (request.baselineMode() == BaselineMode.MANUAL_RUN
            && request.purpose() != ComparisonPurpose.EXPLORATORY) {
            reasons.add("MANUAL_RUN_REPLAY_ON_SHARED_REVISIONS");
        }
        if (request.type() == ComparisonType.INITIAL_BASELINE
            && existingApproved.isPresent()) {
            reasons.add("ACTIVE_APPROVED_BASELINE_ALREADY_EXISTS");
        }
        if (baseline != null && baseline.versionId().equals(candidate.versionId())) {
            reasons.add("BASELINE_AND_CANDIDATE_ARE_IDENTICAL");
        }

        ResolvedEvidence goldenEvidence = goldenEvidence(
            evaluator, policy, golden, reasons
        );
        ResolvedEvidence productionEvidence = productionEvidence(
            evaluator, policy, production, reasons
        );
        boolean costRequired = costRequired(policy);
        if (costRequired && rateCard.isEmpty()) {
            reasons.add("RATE_CARD_NOT_CONFIGURED");
        }

        UUID id = UUID.randomUUID();
        int runs = request.type() == ComparisonType.PAIR ? 4 : 2;
        long estimatedTokens = (long) (
            golden.itemCount() + production.itemCount()
        ) * runs * 800L;
        Double estimatedCost = rateCard
            .map(card -> estimatedCost(card, estimatedTokens))
            .orElse(null);
        CostEstimateStatus estimateStatus = rateCard.isPresent()
            ? CostEstimateStatus.ESTIMATED
            : CostEstimateStatus.NOT_CONFIGURED;
        CostAttributionStatus costStatus = CostAttributionStatus.UNAVAILABLE;
        String requestHash = canonicalizer.sha256(Map.of(
            "contractVersion", CONTRACT_VERSION,
            "projectId", projectId,
            "evaluatorCode", evaluator,
            "request", request
        ));
        Map<String, Object> resolved = Map.ofEntries(
            Map.entry("contractVersion", CONTRACT_VERSION),
            Map.entry("projectId", projectId),
            Map.entry("evaluatorCode", evaluator),
            Map.entry("actorId", actor),
            Map.entry("profilePublicationId", profilePublicationId),
            Map.entry("requestHash", requestHash),
            Map.entry("baseline", baseline == null ? "NONE" : baseline),
            Map.entry("candidate", candidate),
            Map.entry("policy", policy),
            Map.entry("evidence", List.of(goldenEvidence, productionEvidence)),
            Map.entry("rateCard", rateCard.<Object>map(value -> value)
                .orElse("NOT_CONFIGURED")),
            Map.entry("estimatedTokens", estimatedTokens),
            Map.entry("estimatedCost", estimatedCost == null
                ? "UNAVAILABLE" : estimatedCost),
            Map.entry("costEstimateStatus", estimateStatus),
            Map.entry("actualCostAttributionStatus", costStatus),
            Map.entry("baselineHeadRevision", baselineHeadRevision),
            Map.entry("reasonCodes", reasons)
        );
        String resolvedHash = canonicalizer.sha256(resolved);
        return new ResolvedPreflight(
            id, projectId, evaluator, actor, profilePublicationId,
            request, baselineHeadRevision,
            baseline, candidate,
            policy, List.of(goldenEvidence, productionEvidence), reasons.isEmpty(),
            runs, estimatedTokens, estimatedCost,
            rateCard.orElse(null),
            estimateStatus,
            costStatus, List.copyOf(reasons),
            requestHash, resolvedHash, created, created.plus(PREFLIGHT_TTL)
        );
    }

    private ResolvedEvidence goldenEvidence(
        String evaluator,
        PolicyResolution policy,
        EvidenceResolution source,
        List<String> reasons
    ) {
        boolean heldOut = "HELD_OUT".equals(source.purpose());
        if (!heldOut) {
            reasons.add("GOLDEN_REVISION_MUST_BE_HELD_OUT");
        }
        boolean contaminationClean = "CLEAN".equals(
            source.contaminationStatus()
        );
        if (!contaminationClean) {
            reasons.add("CONTAMINATED".equals(source.contaminationStatus())
                ? "GOLDEN_REVISION_CONTAMINATED"
                : "GOLDEN_CONTAMINATION_STATUS_UNVERIFIED");
        }
        if (!source.allAdjudicated()) {
            reasons.add("GOLDEN_LABELS_NOT_ADJUDICATED");
        }
        String population = canonicalizer.sha256(Map.of(
            "fingerprintVersion", "golden-population-v1",
            "revisionContentHash", source.contentHash(),
            "policyHash", policy.contentHash(),
            "evaluatorCode", evaluator,
            "slice", "ALL"
        ));
        EvidenceRevisionRef ref = new EvidenceRevisionRef(
            EvidenceSource.GOLDEN, source.datasetId(), source.revisionId(),
            population, source.contentHash(), null
        );
        boolean ready = heldOut && contaminationClean && source.allAdjudicated();
        return new ResolvedEvidence(
            ref, ready ? "READY" : "BLOCKED",
            ready ? source.itemCount() : 0,
            source.itemCount(), ready ? 0 : source.itemCount(),
            (double) source.itemCount()
        );
    }

    private ResolvedEvidence productionEvidence(
        String evaluator,
        PolicyResolution policy,
        EvidenceResolution source,
        List<String> reasons
    ) {
        if (!"PRODUCTION_MONITORING".equals(source.purpose())) {
            reasons.add("PRODUCTION_REVISION_PURPOSE_INVALID");
        }
        if (!"PUBLISHED".equals(source.annotationBatchStatus())) {
            reasons.add("PRODUCTION_ANNOTATION_BATCH_NOT_PUBLISHED");
        }
        if (source.selectedSampleHash() == null
            || source.samplingDesignDigest() == null) {
            reasons.add("PRODUCTION_SAMPLING_LINEAGE_INCOMPLETE");
        }
        boolean readyPilot = source.pilotSnapshotId() != null
            && "READY".equals(source.pilotStatus())
            && source.pilotSnapshotHash() != null
            && source.pilotSnapshotHash().equals(source.batchPilotHash());
        if (!readyPilot) {
            reasons.add("PRODUCTION_READY_PILOT_SNAPSHOT_REQUIRED");
        }
        if (source.effectiveSampleSize() == null
            || !Double.isFinite(source.effectiveSampleSize())
            || source.effectiveSampleSize() <= 0.0) {
            reasons.add("PRODUCTION_EFFECTIVE_SAMPLE_SIZE_UNAVAILABLE");
        }
        if (!source.allAdjudicated()) {
            reasons.add("PRODUCTION_LABELS_NOT_ADJUDICATED");
        }
        String manifest = source.selectedSampleHash() == null
            ? source.contentHash() : source.selectedSampleHash();
        String design = source.samplingDesignDigest() == null
            ? "0".repeat(64) : source.samplingDesignDigest();
        String population = canonicalizer.sha256(Map.of(
            "fingerprintVersion", "production-population-v1",
            "revisionContentHash", source.contentHash(),
            "selectedSampleHash", manifest,
            "samplingDesignDigest", design,
            "pilotSnapshotId", source.pilotSnapshotId() == null
                ? "MISSING" : source.pilotSnapshotId(),
            "pilotSnapshotHash", source.pilotSnapshotHash() == null
                ? "MISSING" : source.pilotSnapshotHash(),
            "policyHash", policy.contentHash(),
            "evaluatorCode", evaluator,
            "slice", "ALL"
        ));
        EvidenceRevisionRef ref = new EvidenceRevisionRef(
            EvidenceSource.PRODUCTION, source.datasetId(), source.revisionId(),
            population, manifest, design
        );
        int target = source.targetSize() == null
            ? powerTarget(policy, source.itemCount()) : source.targetSize();
        int labeled = source.adjudicatedSize() == null
            ? (source.allAdjudicated() ? source.itemCount() : 0)
            : source.adjudicatedSize();
        int remaining = source.remainingLabels() == null
            ? Math.max(0, target - labeled) : source.remainingLabels();
        if (source.effectiveSampleSize() != null
            && Double.isFinite(source.effectiveSampleSize())) {
            remaining = Math.max(
                remaining,
                Math.max(0, (int) Math.ceil(
                    target - source.effectiveSampleSize()
                ))
            );
        }
        if (remaining > 0) reasons.add("PRODUCTION_SAMPLE_INSUFFICIENT");
        String status = reasons.stream().anyMatch(reason ->
            reason.startsWith("PRODUCTION_")) ? "BLOCKED" : "READY";
        return new ResolvedEvidence(
            ref, status, labeled, target, remaining,
            source.effectiveSampleSize()
        );
    }

    private static double estimatedCost(
        RateCardResolution rateCard,
        long estimatedTokens
    ) {
        if (!rateCard.modelCallRequired()) return 0.0;
        BigDecimal conservativeRate = rateCard.inputTokenRate().max(
            rateCard.outputTokenRate()
        );
        return BigDecimal.valueOf(estimatedTokens)
            .multiply(conservativeRate)
            .divide(BigDecimal.valueOf(1_000_000L), 12, RoundingMode.HALF_EVEN)
            .doubleValue();
    }

    private int powerTarget(PolicyResolution policy, int observed) {
        try {
            PushEvaluatorQualityPolicyService.PolicyDraft draft = mapper.convertValue(
                policy.policy(), PushEvaluatorQualityPolicyService.PolicyDraft.class
            );
            MetricCode metric = draft.primaryMetric();
            double mde = draft.statisticalPolicy().minimumDetectableDeltas()
                .getOrDefault(metric, 0.05);
            return statistics.pairedSampleSizeTarget(
                observed, 0.5, 0.2, mde,
                draft.statisticalPolicy().alpha(),
                draft.statisticalPolicy().power(), 1.5, 0.9
            ).target();
        } catch (RuntimeException invalidPolicy) {
            return Math.max(1, observed);
        }
    }

    private boolean costRequired(PolicyResolution policy) {
        try {
            return mapper.convertValue(
                policy.policy(), PushEvaluatorQualityPolicyService.PolicyDraft.class
            ).technicalPolicy().costGateRequired();
        } catch (RuntimeException invalidPolicy) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY, "POLICY_SNAPSHOT_CANNOT_BE_RESOLVED",
                invalidPolicy
            );
        }
    }

    private static void validateSelectorShape(PreflightRequest request) {
        if (request == null || request.type() == null || request.purpose() == null
            || request.baselineMode() == null || request.candidateVersionId() == null
            || request.policyVersionId() == null || request.goldenRevisionId() == null
            || request.productionRevisionId() == null) {
            throw new PushQualityFailure(BAD_REQUEST, "PREFLIGHT_SELECTOR_INCOMPLETE");
        }
        boolean pair = request.type() == ComparisonType.PAIR;
        if (pair && request.baselineMode() == BaselineMode.NONE) {
            throw new PushQualityFailure(BAD_REQUEST, "PAIR_BASELINE_REQUIRED");
        }
        if (!pair && request.baselineMode() != BaselineMode.NONE) {
            throw new PushQualityFailure(
                BAD_REQUEST, "INITIAL_BASELINE_MUST_USE_NONE_SELECTOR"
            );
        }
        if (request.baselineMode() == BaselineMode.MANUAL_RUN
            && (request.baselineId() == null || request.baselineId().isBlank())) {
            throw new PushQualityFailure(BAD_REQUEST, "MANUAL_RUN_ID_REQUIRED");
        }
        if (request.baselineMode() == BaselineMode.MANUAL_RUN) {
            try {
                ManualRunIdentity.parse(request.baselineId());
            } catch (RuntimeException invalid) {
                throw new PushQualityFailure(
                    BAD_REQUEST, "MANUAL_RUN_ID_INVALID", invalid
                );
            }
        }
    }

    private static PreflightRequest normalizeManualRunSelector(
        PreflightRequest request
    ) {
        if (request.baselineMode() != BaselineMode.MANUAL_RUN) return request;
        return new PreflightRequest(
            request.type(), request.purpose(), request.baselineMode(),
            ManualRunIdentity.parse(request.baselineId()).selector(),
            request.candidateVersionId(), request.policyVersionId(),
            request.goldenRevisionId(), request.productionRevisionId()
        );
    }

    private static ManualRunIdentity manualRun(PreflightRequest request) {
        return request.baselineMode() == BaselineMode.MANUAL_RUN
            ? ManualRunIdentity.parse(request.baselineId())
            : null;
    }

    private static String evaluator(String value) {
        String result = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!result.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return result;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_COMPARISON_ACTOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_COMPARISON_ACTOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static String requireIdempotencyKey(String value) {
        if (value == null || value.isBlank() || value.length() < 16
            || value.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return value.trim();
    }
}
