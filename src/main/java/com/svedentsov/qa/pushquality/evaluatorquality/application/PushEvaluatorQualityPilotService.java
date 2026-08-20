package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.CalibrationRevision;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.CreatePilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.EvidenceRow;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.Pilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.PilotSlot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.ReadyPilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.SlotSeed;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualitySampleSizeService.PilotSnapshot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualitySampleSizeService.TargetPlan;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PilotJointCell;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.UNPROCESSABLE_ENTITY;

/** Creates and deterministically aggregates server-authoritative pilots. */
@Service
public final class PushEvaluatorQualityPilotService {

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityPilotPort pilots;
    private final PushEvaluatorQualityPolicyPort policies;
    private final PushEvaluatorQualityComparisonPort comparisons;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualitySampleSizeService sampleSizes;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityPilotService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityPolicyPort policies,
        PushEvaluatorQualityComparisonPort comparisons,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, pilots, policies, comparisons, mapper,
            Clock.systemUTC()
        );
    }

    PushEvaluatorQualityPilotService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityPolicyPort policies,
        PushEvaluatorQualityComparisonPort comparisons,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.pilots = Objects.requireNonNull(pilots, "pilots");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.comparisons = Objects.requireNonNull(comparisons, "comparisons");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.sampleSizes = new PushEvaluatorQualitySampleSizeService();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Flux<Pilot> list(UUID projectId, String evaluatorCode) {
        String evaluator = evaluatorCode == null ? null : evaluator(evaluatorCode);
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenMany(pilots.list(projectId, evaluator));
    }

    public Mono<Pilot> find(UUID projectId, UUID pilotId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(pilots.find(projectId, pilotId))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "ANNOTATION_PILOT_NOT_FOUND"
            )));
    }

    public Mono<Pilot> create(
        UUID projectId,
        String evaluatorCode,
        ComparisonType mode,
        UUID policyVersionId,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID profilePublicationId,
        UUID baselineVersionId,
        UUID candidateVersionId,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed,
        String idempotencyKey,
        UUID correlationId
    ) {
        String evaluator = evaluator(evaluatorCode);
        validateShape(
            mode, policyVersionId, datasetId, datasetRevisionId,
            profilePublicationId, baselineVersionId, candidateVersionId,
            designEffect, expectedUsableFraction, simulationReplications
        );
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).then(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE))
                .thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                publishedPolicy(projectId, evaluator, policyVersionId),
                pilots.findCalibrationRevision(
                    projectId, datasetId, datasetRevisionId
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    UNPROCESSABLE_ENTITY,
                    "CALIBRATION_DATASET_REVISION_REQUIRED"
                ))),
                comparisons.findVersion(evaluator, candidateVersionId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "PILOT_CANDIDATE_VERSION_NOT_FOUND"
                    ))),
                baseline(mode, evaluator, baselineVersionId)
            ).flatMap(parts -> createResolved(
                projectId, evaluator, mode, profilePublicationId,
                designEffect, expectedUsableFraction, simulationReplications,
                deterministicSeed, identity, parts.getT1(), parts.getT2(),
                parts.getT4(), parts.getT3(), idempotencyKey, correlationId
            )));
    }

    Mono<Pilot> aggregate(Pilot pilot, String workerId) {
        return Mono.zip(
                pilots.loadEvidence(pilot.id(), pilot.mode()).collectList(),
                pilots.slots(pilot.id()).collectList()
            )
            .map(parts -> ready(pilot, parts.getT1(), parts.getT2()))
            .flatMap(ready -> pilots.markReady(new ReadyPilot(
                pilot.id(), pilot.aggregateRevision(), ready.snapshot(),
                ready.snapshotHash(), ready.target().methodVersion(),
                ready.target().target(), ready.target().observed(),
                ready.target().remaining(), workerId, clock.instant()
            )));
    }

    private Mono<Pilot> createResolved(
        UUID projectId,
        String evaluator,
        ComparisonType mode,
        UUID profilePublicationId,
        double designEffect,
        double expectedUsableFraction,
        int replications,
        long seed,
        RequestIdentity identity,
        StoredPolicy policy,
        CalibrationRevision revision,
        Optional<EvaluatorVersionRef> baseline,
        EvaluatorVersionRef candidate,
        String idempotencyKey,
        UUID correlationId
    ) {
        UUID pilotId = UUID.randomUUID();
        List<SlotSeed> slots = new ArrayList<>();
        baseline.ifPresent(value -> slots.add(slot(
            pilotId, projectId, evaluator, policy.id(), revision,
            profilePublicationId, ComparisonSide.BASELINE, value
        )));
        slots.add(slot(
            pilotId, projectId, evaluator, policy.id(), revision,
            profilePublicationId, ComparisonSide.CANDIDATE, candidate
        ));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("contractVersion", "annotation-pilot-create-v1");
        request.put("projectId", projectId);
        request.put("evaluatorCode", evaluator);
        request.put("mode", mode);
        request.put("policyVersionId", policy.id());
        request.put("policyContentHash", policy.contentHash());
        request.put("datasetId", revision.datasetId());
        request.put("datasetRevisionId", revision.revisionId());
        request.put("datasetContentHash", revision.contentHash());
        request.put("itemLineageDigest", revision.itemLineageDigest());
        request.put("profilePublicationId", profilePublicationId);
        request.put("baselineVersionId", baseline
            .map(EvaluatorVersionRef::versionId).orElse(null));
        request.put("candidateVersionId", candidate.versionId());
        request.put("designEffect", designEffect);
        request.put("expectedUsableFraction", expectedUsableFraction);
        request.put("simulationReplications", replications);
        request.put("deterministicSeed", seed);
        String requestHash = canonicalizer.sha256(request);
        Instant now = clock.instant();
        return pilots.create(new CreatePilot(
                pilotId, projectId, evaluator, mode, policy.id(),
                policy.contentHash(), revision, profilePublicationId,
                baseline.orElse(null), candidate, designEffect,
                expectedUsableFraction, replications, seed, requestHash,
                keyHash(idempotencyKey), actor(identity),
                correlationId == null ? UUID.randomUUID() : correlationId,
                slots, now
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "ANNOTATION_PILOT_IDEMPOTENCY_CONFLICT"
            )));
    }

    private SlotSeed slot(
        UUID pilotId,
        UUID projectId,
        String evaluator,
        UUID policyId,
        CalibrationRevision revision,
        UUID publicationId,
        ComparisonSide side,
        EvaluatorVersionRef version
    ) {
        UUID slotId = UUID.nameUUIDFromBytes((
            "annotation-pilot-slot-v1:" + pilotId + ":" + side
        ).getBytes(StandardCharsets.UTF_8));
        Map<String, Object> request = Map.ofEntries(
            Map.entry("contractVersion", "annotation-pilot-slot-v1"),
            Map.entry("pilotId", pilotId),
            Map.entry("projectId", projectId),
            Map.entry("evaluatorCode", evaluator),
            Map.entry("policyVersionId", policyId),
            Map.entry("datasetId", revision.datasetId()),
            Map.entry("datasetRevisionId", revision.revisionId()),
            Map.entry("profilePublicationId", publicationId),
            Map.entry("side", side),
            Map.entry("evaluatorVersionId", version.versionId()),
            Map.entry("artifactDigest", version.artifactDigest())
        );
        return new SlotSeed(
            slotId, side, version, canonicalizer.sha256(request),
            PushEvaluatorQualityPolicyService.sha256Text(
                PushEvaluatorQualityPilotWorker.launchKey(slotId)
            )
        );
    }

    private ReadyResult ready(
        Pilot pilot,
        List<EvidenceRow> rows,
        List<PilotSlot> slots
    ) {
        if (rows.size() != pilot.revision().itemCount()
            || rows.stream().map(EvidenceRow::revisionItemId).distinct().count()
                != rows.size()) {
            throw new PilotAggregationFailure("PILOT_ITEM_LINEAGE_INCOMPLETE");
        }
        int expectedSlots = pilot.mode() == ComparisonType.PAIR ? 2 : 1;
        if (slots.size() != expectedSlots || slots.stream().anyMatch(slot ->
            slot.testRunId() == null
                || slot.runProfilePublicationId() == null
                || slot.status() != com.svedentsov.qa.pushquality
                    .evaluatorquality.domain.PushEvaluatorQualityContracts
                    .RunSlotStatus.COMPLETED)) {
            throw new PilotAggregationFailure("PILOT_RUN_LINEAGE_INCOMPLETE");
        }
        PolicyDraft policy;
        try {
            policy = mapper.convertValue(pilot.policy(), PolicyDraft.class);
        } catch (RuntimeException invalid) {
            throw new PilotAggregationFailure("PILOT_POLICY_SNAPSHOT_INVALID", invalid);
        }
        Map<CellKey, Integer> counts = new LinkedHashMap<>();
        for (EvidenceRow row : rows) {
            Optional<Boolean> oracle = oracle(
                row.oracleSnapshot(), pilot.evaluatorCode(), policy
            );
            if (oracle.isEmpty()) continue;
            PredictedClass candidate = prediction(
                row.candidateStatus(), row.candidatePrediction(),
                row.candidateErrorCode(), pilot.evaluatorCode(), policy
            );
            PredictedClass baseline = pilot.mode() == ComparisonType.PAIR
                ? prediction(
                    row.baselineStatus(), row.baselinePrediction(),
                    row.baselineErrorCode(), pilot.evaluatorCode(), policy
                ) : null;
            counts.merge(new CellKey(
                row.stratum(), oracle.get(), baseline, candidate
            ), 1, Integer::sum);
        }
        List<PilotJointCell> cells = counts.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(entry -> new PilotJointCell(
                entry.getKey().stratum(), entry.getKey().oraclePositive(),
                entry.getKey().baseline(), entry.getKey().candidate(),
                entry.getValue()
            )).toList();
        PilotSnapshot input = new PilotSnapshot(
            pilot.mode(), pilot.designEffect(), pilot.expectedUsableFraction(),
            pilot.simulationReplications(), pilot.deterministicSeed(), cells
        );
        TargetPlan target;
        try {
            target = sampleSizes.calculate(policy, input);
        } catch (RuntimeException invalid) {
            throw new PilotAggregationFailure(
                "PILOT_SAMPLE_SIZE_CANNOT_BE_CALCULATED", invalid
            );
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("snapshotVersion", "annotation-pilot-ready-v1");
        snapshot.put("mode", pilot.mode());
        snapshot.put("sampleSizeMethod", target.methodVersion());
        snapshot.put("policyVersionId", pilot.policyVersionId());
        snapshot.put("policyContentHash", pilot.policyContentHash());
        snapshot.put("datasetId", pilot.revision().datasetId());
        snapshot.put("datasetRevisionId", pilot.revision().revisionId());
        snapshot.put("datasetContentHash", pilot.revision().contentHash());
        snapshot.put("itemLineageDigest", pilot.revision().itemLineageDigest());
        snapshot.put("profilePublicationId", pilot.profilePublicationId());
        snapshot.put("baselineVersion", pilot.baseline());
        snapshot.put("candidateVersion", pilot.candidate());
        snapshot.put("runSlots", slots.stream()
            .sorted(Comparator.comparing(PilotSlot::side))
            .map(slot -> Map.of(
                "side", slot.side(),
                "slotId", slot.id(),
                "runId", slot.testRunId(),
                "runProfilePublicationId", slot.runProfilePublicationId(),
                "requestFingerprint", slot.requestFingerprint(),
                "evaluatorVersionId", slot.version().versionId(),
                "artifactDigest", slot.version().artifactDigest()
            )).toList());
        snapshot.put("designEffect", pilot.designEffect());
        snapshot.put("expectedUsableFraction", pilot.expectedUsableFraction());
        snapshot.put("simulationReplications", pilot.simulationReplications());
        snapshot.put("deterministicSeed", pilot.deterministicSeed());
        snapshot.put("jointCells", cells);
        snapshot.put("target", target);
        JsonNode value = mapper.valueToTree(snapshot);
        return new ReadyResult(value, canonicalizer.sha256(value), target);
    }

    private Mono<StoredPolicy> publishedPolicy(
        UUID projectId,
        String evaluator,
        UUID policyId
    ) {
        return policies.list(projectId, evaluator)
            .filter(policy -> policy.id().equals(policyId)
                && policy.status() == PolicyStatus.PUBLISHED)
            .next()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUBLISHED_EVALUATOR_QUALITY_POLICY_REQUIRED"
            )));
    }

    private Mono<Optional<EvaluatorVersionRef>> baseline(
        ComparisonType mode,
        String evaluator,
        UUID versionId
    ) {
        if (mode == ComparisonType.INITIAL_BASELINE) {
            return Mono.just(Optional.empty());
        }
        return comparisons.findVersion(evaluator, versionId)
            .map(Optional::of)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                UNPROCESSABLE_ENTITY, "PILOT_BASELINE_VERSION_NOT_FOUND"
            )));
    }

    private static Optional<Boolean> oracle(
        JsonNode oracle,
        String evaluator,
        PolicyDraft policy
    ) {
        JsonNode value = oracle.path("evaluatorExpectations").path(evaluator);
        if (value.isMissingNode() || value.isNull()) {
            throw new PilotAggregationFailure("PILOT_ORACLE_OUTCOME_MISSING");
        }
        Outcome outcome = outcome(policy, decision(value));
        return outcome == Outcome.ABSTAINED ? Optional.empty()
            : Optional.of(outcome == Outcome.POSITIVE);
    }

    private static PredictedClass prediction(
        String status,
        JsonNode prediction,
        String errorCode,
        String evaluator,
        PolicyDraft policy
    ) {
        if (status == null || "MISSING".equals(status)) {
            return PredictedClass.MISSING;
        }
        if ("FAILED".equals(status) || errorCode != null) {
            return PredictedClass.ERROR;
        }
        JsonNode value = prediction == null ? null : prediction.path(evaluator);
        if (value == null || value.isMissingNode() || value.isNull()
            || value.path("decision").isMissingNode()) {
            return PredictedClass.MISSING;
        }
        return switch (outcome(policy, value)) {
            case POSITIVE -> PredictedClass.POSITIVE;
            case NEGATIVE -> PredictedClass.NEGATIVE;
            case ABSTAINED -> PredictedClass.ABSTAIN;
        };
    }

    private static Outcome outcome(PolicyDraft policy, JsonNode value) {
        String raw = decision(value);
        JsonNode score = value.path("score");
        if ("ABSTAIN".equals(normalize(raw)) && score.isNumber()) {
            var mapping = policy.numericOutcomeMapping();
            if (mapping == null) {
                throw new PilotAggregationFailure(
                    "POLICY_NUMERIC_OUTCOME_MAPPING_REQUIRED"
                );
            }
            double numeric = score.doubleValue();
            if (!Double.isFinite(numeric) || numeric < 0 || numeric > 1) {
                throw new PilotAggregationFailure(
                    "EVALUATOR_NUMERIC_SCORE_INVALID"
                );
            }
            return mappedOutcome(numeric < mapping.threshold()
                ? mapping.belowThreshold()
                : mapping.atOrAboveThreshold());
        }
        return outcome(policy, raw);
    }

    private static Outcome outcome(PolicyDraft policy, String raw) {
        String key = normalize(raw);
        String mapped = policy.outcomeMapping().entrySet().stream()
            .filter(entry -> normalize(entry.getKey()).equals(key))
            .map(Map.Entry::getValue).findFirst().orElse(null);
        if (mapped == null) {
            throw new PilotAggregationFailure("POLICY_OUTCOME_MAPPING_INCOMPLETE");
        }
        return mappedOutcome(mapped);
    }

    private static Outcome mappedOutcome(String mapped) {
        return switch (normalize(mapped)) {
            case "POSITIVE" -> Outcome.POSITIVE;
            case "NEGATIVE" -> Outcome.NEGATIVE;
            case "ABSTAIN", "ABSTAINED", "NOT_APPLICABLE" ->
                Outcome.ABSTAINED;
            default -> throw new PilotAggregationFailure(
                "POLICY_OUTCOME_MAPPING_INVALID"
            );
        };
    }

    private static String decision(JsonNode value) {
        JsonNode decision = value.path("decision");
        if (!decision.isTextual() || decision.asText().isBlank()) {
            throw new PilotAggregationFailure("EVALUATOR_OUTCOME_MISSING");
        }
        return decision.asText();
    }

    private static void validateShape(
        ComparisonType mode,
        UUID policyId,
        UUID datasetId,
        UUID revisionId,
        UUID publicationId,
        UUID baselineId,
        UUID candidateId,
        double designEffect,
        double usable,
        int replications
    ) {
        if (mode == null || policyId == null || datasetId == null
            || revisionId == null || publicationId == null
            || candidateId == null) {
            throw new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_PILOT_EXACT_LINEAGE_REQUIRED"
            );
        }
        if (mode == ComparisonType.PAIR && baselineId == null
            || mode == ComparisonType.INITIAL_BASELINE && baselineId != null) {
            throw new PushQualityFailure(
                BAD_REQUEST, mode == ComparisonType.PAIR
                    ? "PAIR_PILOT_BASELINE_REQUIRED"
                    : "INITIAL_BASELINE_PILOT_FORBIDS_BASELINE"
            );
        }
        if (mode == ComparisonType.PAIR && baselineId.equals(candidateId)) {
            throw new PushQualityFailure(
                BAD_REQUEST, "PAIR_PILOT_DISTINCT_VERSIONS_REQUIRED"
            );
        }
        if (!Double.isFinite(designEffect) || designEffect < 1
            || !Double.isFinite(usable) || usable <= 0 || usable > 1
            || replications < 1_000 || replications > 100_000) {
            throw new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_PILOT_SETTINGS_INVALID"
            );
        }
    }

    private static String keyHash(String value) {
        if (value == null || value.isBlank() || value.length() < 16
            || value.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return PushEvaluatorQualityPolicyService.sha256Text(value.trim());
    }

    private static String evaluator(String value) {
        String code = normalize(value);
        if (!code.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return code;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_ANNOTATION_PILOT_ACTOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_ANNOTATION_PILOT_ACTOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private enum Outcome { POSITIVE, NEGATIVE, ABSTAINED }

    private record CellKey(
        String stratum,
        boolean oraclePositive,
        PredictedClass baseline,
        PredictedClass candidate
    ) implements Comparable<CellKey> {
        private CellKey {
            stratum = stratum == null || stratum.isBlank() ? "ALL" : stratum;
        }

        @Override
        public int compareTo(CellKey other) {
            return Comparator.comparing(CellKey::stratum)
                .thenComparing(CellKey::oraclePositive)
                .thenComparing(value -> Objects.toString(value.baseline(), "NONE"))
                .thenComparing(value -> value.candidate().name())
                .compare(this, other);
        }
    }

    private record ReadyResult(
        JsonNode snapshot,
        String snapshotHash,
        TargetPlan target
    ) {
    }

    static final class PilotAggregationFailure extends RuntimeException {
        private final String code;

        PilotAggregationFailure(String code) {
            super(code);
            this.code = code;
        }

        PilotAggregationFailure(String code, Throwable cause) {
            super(code, cause);
            this.code = code;
        }

        String code() {
            return code;
        }
    }
}
