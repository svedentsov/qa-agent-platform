package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.ReliabilityEstimate;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessPort.AssessmentResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessPort.EvaluatorAssessment;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessPort.Observation;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.UNAUTHORIZED;

@Service
public final class PushGoldenReadinessService {

    static final int AGREEMENT_BOOTSTRAP_REPLICATIONS = 2_000;
    static final double AGREEMENT_CONFIDENCE_LEVEL = 0.95;

    /** Shared design slices that the closed corpus must cover for every code. */
    static final Set<String> REQUIRED_SHARED_SLICES = Set.of(
        "BASE",
        "LENGTH_SHORT",
        "LENGTH_LONG",
        "WITH_INSIGHT",
        "WITHOUT_INSIGHT",
        "HAS_NUMBER",
        "HAS_NON_ASCII",
        "HAS_SUPPLEMENTARY_UNICODE"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenReadinessPort readiness;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualityStatistics statistics;
    private final Clock clock;

    @Autowired
    public PushGoldenReadinessService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenReadinessPort readiness,
        ObjectMapper mapper
    ) {
        this(projects, permissions, readiness, mapper, Clock.systemUTC());
    }

    PushGoldenReadinessService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenReadinessPort readiness,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.readiness = Objects.requireNonNull(readiness, "readiness");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.statistics = new PushEvaluatorQualityStatistics();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<AssessmentResult> assess(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireRevision(programId, expectedProgramRevision);
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                readiness.findContext(projectId, programId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
                    ))),
                readiness.listObservations(projectId, programId).collectList()
            ).flatMap(parts -> assess(
                identity, parts.getT1(), parts.getT2(),
                expectedProgramRevision, key, correlationId
            )));
    }

    public Mono<PushGoldenReadinessPort.ExpansionResult> expand(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireRevision(programId, expectedProgramRevision);
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> {
                Instant now = clock.instant();
                Map<String, Object> request = Map.of(
                    "schemaVersion",
                        "push-quality-golden-wave-expand-command-v1",
                    "projectId", projectId,
                    "programId", programId,
                    "expectedProgramRevision", expectedProgramRevision
                );
                return readiness.expandWave(
                    new PushGoldenReadinessPort.ExpandWave(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision, actor(identity),
                        actorUserId(identity),
                        PushEvaluatorQualityPolicyService.sha256Text(key),
                        canonicalizer.sha256(request),
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        now
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_WAVE_EXPANSION_NOT_RECOMMENDED_OR_STALE"
                )));
            });
    }

    private Mono<AssessmentResult> assess(
        RequestIdentity identity,
        PushGoldenReadinessPort.ProgramContext context,
        List<Observation> observations,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (!"LABELING".equals(context.status())
            || context.aggregateRevision() != expectedProgramRevision) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_READINESS_PROGRAM_NOT_LABELING_OR_STALE"
            ));
        }
        Map<UUID, List<Observation>> byPlan = observations.stream()
            .collect(Collectors.groupingBy(
                Observation::planId, LinkedHashMap::new, Collectors.toList()
            ));
        if (byPlan.size() != context.expectedEvaluatorCount()) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_READINESS_EVALUATOR_SET_INCOMPLETE"
            ));
        }
        List<EvaluatorAssessment> assessments = byPlan.values().stream()
            .map(rows -> assessPlan(context, rows))
            .sorted(Comparator.comparing(
                EvaluatorAssessment::evaluatorCode
            ))
            .toList();
        int currentTarget = assessments.stream()
            .mapToInt(EvaluatorAssessment::requiredTarget)
            .min().orElseThrow();
        if (assessments.stream().anyMatch(value ->
            value.requiredTarget() != currentTarget)) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_WAVE_TARGETS_DIVERGED"
            ));
        }
        int ready = (int) assessments.stream()
            .filter(value -> "READY".equals(value.status())).count();
        String recommendation;
        Integer nextTarget = null;
        if (ready == assessments.size()) {
            recommendation = "READY_TO_PUBLISH";
        } else {
            int candidate = currentTarget + context.targetIncrement();
            int ceiling = Math.min(
                context.maximumTarget(), context.sourceItemCount()
            );
            if (candidate <= ceiling) {
                recommendation = "EXPAND_BY_" + context.targetIncrement();
                nextTarget = candidate;
            } else if (context.sourceItemCount() < context.maximumTarget()) {
                recommendation = "NEW_CORPUS_REQUIRED";
            } else {
                recommendation = "MAXIMUM_REACHED";
            }
        }
        Instant now = clock.instant();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion",
            "push-quality-golden-readiness-command-v1");
        request.put("projectId", context.projectId());
        request.put("programId", context.id());
        request.put("expectedProgramRevision", expectedProgramRevision);
        request.put("currentTarget", currentTarget);
        request.put("nextTarget", nextTarget);
        request.put("recommendation", recommendation);
        request.put("assessmentHashes", assessments.stream().map(
            EvaluatorAssessment::readinessHash
        ).toList());
        return readiness.recordAssessment(
            new PushGoldenReadinessPort.RecordAssessment(
                UUID.randomUUID(), context.projectId(), context.id(),
                expectedProgramRevision, actor(identity),
                actorUserId(identity),
                PushEvaluatorQualityPolicyService.sha256Text(idempotencyKey),
                canonicalizer.sha256(request),
                correlationId == null ? UUID.randomUUID() : correlationId,
                now, currentTarget, nextTarget, recommendation, assessments
            )
        ).switchIfEmpty(Mono.error(new PushQualityFailure(
            CONFLICT, "GOLDEN_READINESS_ASSESSMENT_CONFLICT_OR_STALE"
        )));
    }

    private EvaluatorAssessment assessPlan(
        PushGoldenReadinessPort.ProgramContext context,
        List<Observation> sourceRows
    ) {
        List<Observation> rows = sourceRows.stream()
            .sorted(Comparator.comparingInt(Observation::ordinal)
                .thenComparing(Observation::unitId))
            .toList();
        Observation head = rows.getFirst();
        Set<String> reasons = new LinkedHashSet<>();
        if (!"READY_TO_PUBLISH".equals(head.batchStatus())) {
            reasons.add("ANNOTATION_QUEUE_NOT_CLOSED");
        }
        if (rows.size() != head.requiredTarget()) {
            reasons.add("SELECTED_WAVE_INCOMPLETE");
        }

        int positives = 0;
        int negatives = 0;
        List<List<String>> ratings = new ArrayList<>(rows.size());
        Set<String> requiredSlices = requiredSlices(head);
        Map<String, Integer> sliceCounts = requiredSlices.stream()
            .collect(Collectors.toMap(
                value -> value, ignored -> 0,
                Integer::sum, LinkedHashMap::new
            ));
        for (Observation row : rows) {
            if (!"ADJUDICATED".equals(row.assignmentState())
                || row.finalLabel() == null
                || row.reviewerALabel() == null
                || row.reviewerBLabel() == null) {
                reasons.add("DOUBLE_BLIND_ORACLE_INCOMPLETE");
                continue;
            }
            ratings.add(List.of(row.reviewerALabel(), row.reviewerBLabel()));
            String outcome = outcome(row.finalLabel(), head.outcomeMapping());
            if ("POSITIVE".equals(outcome)) positives++;
            else if ("NEGATIVE".equals(outcome)) negatives++;
            else reasons.add("ORACLE_OUTCOME_UNMAPPED_OR_ABSTAINED");
            Set<String> rowSlices = jsonStrings(row.sliceCodes());
            requiredSlices.forEach(slice -> {
                if (rowSlices.contains(slice)) {
                    sliceCounts.computeIfPresent(slice, (key, value) -> value + 1);
                }
            });
        }
        int minimumSlice = sliceCounts.values().stream()
            .mapToInt(Integer::intValue).min().orElse(0);
        ReliabilityEstimate agreement = statistics.krippendorffNominal(
            ratings, AGREEMENT_BOOTSTRAP_REPLICATIONS,
            AGREEMENT_CONFIDENCE_LEVEL, seed(context.id(), head.planId())
        );
        Double alpha = agreement.alpha();
        Double alphaLower = agreement.confidenceInterval().lower();
        Double halfWidth = agreement.confidenceInterval().lower() == null
            ? null : (agreement.confidenceInterval().upper()
                - agreement.confidenceInterval().lower()) / 2.0;
        if (rows.size() < head.requiredTarget()) {
            reasons.add("REQUIRED_TARGET_NOT_REACHED");
        }
        if (positives < context.minimumOraclePositive()) {
            reasons.add("ORACLE_POSITIVE_MINIMUM_NOT_REACHED");
        }
        if (negatives < context.minimumOracleNegative()) {
            reasons.add("ORACLE_NEGATIVE_MINIMUM_NOT_REACHED");
        }
        if (minimumSlice < context.minimumSliceSize()) {
            reasons.add("MANDATORY_SLICE_MINIMUM_NOT_REACHED");
        }
        if (alphaLower == null
            || alphaLower < context.minimumAgreementAlpha()) {
            reasons.add("AGREEMENT_LOWER_BOUND_NOT_REACHED");
        }
        if (halfWidth == null
            || halfWidth > context.maximumAgreementCiHalfWidth()) {
            reasons.add("AGREEMENT_INTERVAL_TOO_WIDE");
        }
        String status = reasons.isEmpty() ? "READY"
            : "INSUFFICIENT_EVIDENCE";
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-evaluator-readiness-v1");
        snapshot.put("programId", context.id());
        snapshot.put("projectId", context.projectId());
        snapshot.put("planId", head.planId());
        snapshot.put("evaluatorCode", head.evaluatorCode());
        snapshot.put("batchId", head.batchId());
        snapshot.put("batchRevision", head.batchRevision());
        snapshot.put("requiredTarget", head.requiredTarget());
        snapshot.put("labeledCount", rows.size());
        snapshot.put("oraclePositiveCount", positives);
        snapshot.put("oracleNegativeCount", negatives);
        snapshot.put("requiredSlices", requiredSlices);
        snapshot.put("sliceCounts", sliceCounts);
        snapshot.put("minimumSliceCount", minimumSlice);
        snapshot.put("agreementStatus", agreement.status().name());
        snapshot.put("agreementAlpha", alpha);
        snapshot.put("agreementAlphaLower", alphaLower);
        snapshot.put("agreementCiHalfWidth", halfWidth);
        snapshot.put("agreementMethod",
            agreement.confidenceInterval().method());
        snapshot.put("agreementReplications",
            AGREEMENT_BOOTSTRAP_REPLICATIONS);
        snapshot.put("reasonCodes", List.copyOf(reasons));
        snapshot.put("status", status);
        JsonNode node = mapper.valueToTree(snapshot);
        return new EvaluatorAssessment(
            head.planId(), head.evaluatorCode(), head.planRevision(),
            head.batchId(), head.batchRevision(), head.requiredTarget(),
            rows.size(), positives, negatives, minimumSlice, alpha,
            alphaLower, halfWidth, status, List.copyOf(reasons), node,
            canonicalizer.sha256(node)
        );
    }

    private static Set<String> requiredSlices(Observation observation) {
        Set<String> result = new LinkedHashSet<>(REQUIRED_SHARED_SLICES);
        JsonNode floors = observation.mandatorySliceFloors();
        if (floors != null && floors.isArray()) {
            floors.forEach(floor -> {
                JsonNode sources = floor.path("sources");
                boolean golden = sources.isArray()
                    && java.util.stream.StreamSupport.stream(
                        sources.spliterator(), false
                    ).anyMatch(value -> "GOLDEN".equals(value.asText()));
                String code = floor.path("sliceCode").asText("")
                    .trim().toUpperCase(Locale.ROOT);
                if (golden && code.matches("^[A-Z0-9_:-]{1,100}$")) {
                    result.add(code);
                }
            });
        }
        return Set.copyOf(result);
    }

    private static String outcome(String label, JsonNode mapping) {
        if (label == null || mapping == null || !mapping.isObject()) {
            return "UNMAPPED";
        }
        String normalized = label.trim().toUpperCase(Locale.ROOT);
        String policyLabel = switch (normalized) {
            case "FAIL" -> "BLOCK";
            case "ABSTAIN" -> "ABSTAIN";
            default -> normalized;
        };
        return mapping.path(policyLabel).asText("UNMAPPED")
            .trim().toUpperCase(Locale.ROOT);
    }

    private static Set<String> jsonStrings(JsonNode values) {
        if (values == null || !values.isArray()) return Set.of();
        Set<String> result = new LinkedHashSet<>();
        values.forEach(value -> result.add(
            value.asText("").trim().toUpperCase(Locale.ROOT)
        ));
        return Set.copyOf(result);
    }

    private static long seed(UUID programId, UUID planId) {
        return programId.getMostSignificantBits()
            ^ programId.getLeastSignificantBits()
            ^ planId.getMostSignificantBits()
            ^ planId.getLeastSignificantBits();
    }

    private static void requireRevision(UUID programId, long revision) {
        if (programId == null) {
            throw new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            );
        }
        if (revision < 1) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            );
        }
    }

    private static String idempotencyKey(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() < 16 || result.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return result;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static UUID actorUserId(RequestIdentity identity) {
        try {
            return UUID.fromString(actor(identity));
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"
            );
        }
    }
}
