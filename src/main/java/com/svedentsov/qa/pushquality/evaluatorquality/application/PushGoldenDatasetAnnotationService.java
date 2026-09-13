package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.ReliabilityEstimate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Runs blind double annotation for one evaluator dataset at a time. Reviewer
 * responses never contain sibling data, an oracle, or the other reviewer's
 * vote. Only the exact adjudicator receives both primary votes on disagreement.
 */
@Service
public final class PushGoldenDatasetAnnotationService {

    static final Duration LEASE = Duration.ofMinutes(20);
    static final int AGREEMENT_BOOTSTRAP_REPLICATIONS = 2_000;
    static final double AGREEMENT_CONFIDENCE_LEVEL = 0.95;
    static final int MINIMUM_POSITIVE = 60;
    static final int MINIMUM_NEGATIVE = 60;
    static final int MINIMUM_SLICE = 20;
    static final double MINIMUM_ALPHA_LOWER = 0.8;
    static final double MAXIMUM_ALPHA_CI_HALF_WIDTH = 0.05;

    public record BlindAssignment(
        UUID assignmentId,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String role,
        long assignmentRevision,
        String leaseToken,
        Instant leaseExpiresAt,
        String inputPreview,
        String rubric,
        String stage,
        List<PushGoldenDatasetAnnotationPort.PrimaryVote> primaryVotes,
        int completedByActor,
        int totalInDataset,
        boolean blind
    ) {
        public BlindAssignment {
            primaryVotes = List.copyOf(primaryVotes);
            if (blind && !primaryVotes.isEmpty()) {
                throw new IllegalArgumentException("Blind assignments cannot expose primary votes");
            }
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushArtifactStorePort artifacts;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualityStatistics statistics;
    private final Clock clock;

    @Autowired
    public PushGoldenDatasetAnnotationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetAnnotationPort annotations,
        PushArtifactStorePort artifacts,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, annotations, artifacts, mapper,
            Clock.systemUTC()
        );
    }

    PushGoldenDatasetAnnotationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetAnnotationPort annotations,
        PushArtifactStorePort artifacts,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.annotations = Objects.requireNonNull(
            annotations, "annotations"
        );
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.statistics = new PushEvaluatorQualityStatistics();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PushGoldenDatasetAnnotationPort.Wave> startWave(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedDatasetRevision,
        int targetSize,
        String idempotencyKey,
        UUID correlationId
    ) {
        return startWave(
            projectId, goldenDatasetId, expectedDatasetRevision, targetSize,
            idempotencyKey, correlationId, null
        );
    }

    public Mono<PushGoldenDatasetAnnotationPort.Wave> startWave(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedDatasetRevision,
        int targetSize,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || expectedDatasetRevision < 1
            || targetSize < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_WAVE_REQUEST_INVALID"
            ));
        }
        String keyHash = keyHash(idempotencyKey);
        UUID waveId = PushStableIds.forFact(
            goldenDatasetId, "golden-dataset-wave", keyHash
        );
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_GOLDEN_CURATE
            ).thenReturn(identity))
            .flatMap(identity -> annotations.findContext(
                    projectId, goldenDatasetId
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(context -> {
                    String requestFingerprint = canonicalizer.sha256(Map.of(
                        "schemaVersion",
                        "push-quality-golden-dataset-wave-command-v1",
                        "goldenDatasetId", goldenDatasetId,
                        "evaluatorCode", context.evaluatorCode(),
                        "expectedDatasetRevision",
                        expectedDatasetRevision,
                        "targetSize", targetSize,
                        "idempotencyKeyHash", keyHash
                    ));
                    return annotations.findWave(
                            projectId, goldenDatasetId, waveId
                        )
                        .flatMap(existing -> existing.requestFingerprint()
                            .equals(requestFingerprint)
                            ? annotations.startWave(command(
                            identity, context, existing.waveNumber(),
                            expectedDatasetRevision, targetSize,
                            waveId, requestFingerprint, keyHash,
                            correlationId, mapper.createObjectNode(),
                            List.of(), existing.selectionHash(),
                            aiExecution
                        ))
                            : Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_WAVE_IDEMPOTENCY_CONFLICT"
                        )))
                        .switchIfEmpty(Mono.defer(() -> prepareWave(
                            identity, context, expectedDatasetRevision,
                            targetSize, waveId, requestFingerprint, keyHash,
                            correlationId, aiExecution
                        )));
                }));
    }

    public Mono<PushGoldenDatasetAnnotationPort.Wave> currentWave(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        if (goldenDatasetId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ID_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(annotations.findCurrentWave(projectId, goldenDatasetId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_WAVE_NOT_FOUND"
                ))));
    }

    Mono<PushGoldenDatasetAnnotationPort.Wave> prepareWave(
        PushActor identity,
        PushGoldenDatasetAnnotationPort.DatasetContext context,
        long expectedDatasetRevision,
        int targetSize,
        UUID waveId,
        String requestFingerprint,
        String keyHash,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (!Set.of("CORPUS_FROZEN", "INSUFFICIENT_EVIDENCE")
            .contains(context.status())
            || context.aggregateRevision() != expectedDatasetRevision) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_WAVE_STATUS_OR_REVISION_CONFLICT"
            ));
        }
        int requiredWaveSize = context.currentWaveNumber() == 0
            ? context.requiredTarget()
            : PushGoldenDatasetAnnotationPort.TARGET_INCREMENT;
        if (targetSize != requiredWaveSize
            || context.labeledCount() + targetSize
            > context.maximumTarget()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_WAVE_TARGET_OUT_OF_RANGE"
            ));
        }
        return annotations.listEligibleSources(context.projectId(), context.id())
            .take(targetSize)
            .collectList()
            .flatMap(source -> {
                if (source.size() != targetSize) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DATASET_WAVE_INDEPENDENT_SOURCE_INSUFFICIENT"
                    ));
                }
                List<PushGoldenDatasetAnnotationPort.WaveUnit> units =
                    new ArrayList<>(source.size());
                List<Map<String, Object>> manifestItems =
                    new ArrayList<>(source.size());
                for (int index = 0; index < source.size(); index++) {
                    var item = source.get(index);
                    int ordinal = index + 1;
                    UUID unitId = PushStableIds.forFact(
                        waveId, "golden-dataset-annotation-unit",
                        item.id().toString()
                    );
                    units.add(new PushGoldenDatasetAnnotationPort.WaveUnit(
                        unitId, item.id(), ordinal, item.frozenInputHash(),
                        item.sliceCodes()
                    ));
                    Map<String, Object> manifestItem = new LinkedHashMap<>();
                    manifestItem.put("unitId", unitId);
                    manifestItem.put("sourceItemId", item.id());
                    manifestItem.put("ordinal", ordinal);
                    manifestItem.put("frozenInputHash",
                        item.frozenInputHash());
                    manifestItem.put("sliceCodes", item.sliceCodes());
                    manifestItems.add(manifestItem);
                }
                Map<String, Object> manifest = new LinkedHashMap<>();
                manifest.put("schemaVersion",
                    "push-quality-golden-dataset-selection-v1");
                manifest.put("goldenDatasetId", context.id());
                manifest.put("evaluatorCode", context.evaluatorCode());
                manifest.put("waveId", waveId);
                manifest.put("waveNumber", context.currentWaveNumber() + 1);
                manifest.put("targetSize", targetSize);
                manifest.put("items", manifestItems);
                JsonNode manifestNode = mapper.valueToTree(manifest);
                return annotations.startWave(command(
                        identity, context, context.currentWaveNumber() + 1,
                        expectedDatasetRevision, targetSize, waveId,
                        requestFingerprint, keyHash, correlationId,
                        manifestNode, units,
                        canonicalizer.sha256(manifestNode), aiExecution
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DATASET_WAVE_CONFLICT_OR_STALE"
                    )));
            });
    }

    private PushGoldenDatasetAnnotationPort.StartWave command(
        PushActor identity,
        PushGoldenDatasetAnnotationPort.DatasetContext context,
        int waveNumber,
        long expectedDatasetRevision,
        int targetSize,
        UUID waveId,
        String requestFingerprint,
        String keyHash,
        UUID correlationId,
        JsonNode selectionManifest,
        List<PushGoldenDatasetAnnotationPort.WaveUnit> units,
        String selectionHash,
        PushGoldenAiExecution aiExecution
    ) {
        return new PushGoldenDatasetAnnotationPort.StartWave(
            waveId,
            PushStableIds.forFact(
                waveId, "golden-dataset-event", "LABELING_STARTED"
            ),
            context.projectId(), context.id(), context.evaluatorCode(),
            waveNumber, targetSize, expectedDatasetRevision,
            selectionManifest, selectionHash,
            units, requestFingerprint, keyHash, actor(identity),
            actorUserId(identity),
            correlationId == null ? UUID.randomUUID() : correlationId,
            clock.instant(), aiExecution
        );
    }

    public Mono<BlindAssignment> claim(
        UUID projectId,
        UUID goldenDatasetId,
        boolean adjudicator
    ) {
        return claim(projectId, goldenDatasetId, adjudicator, null);
    }

    public Mono<BlindAssignment> claim(
        UUID projectId,
        UUID goldenDatasetId,
        boolean adjudicator,
        UUID aiPrincipalGrantId
    ) {
        if (goldenDatasetId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ID_REQUIRED"
            ));
        }
        String permission = aiPrincipalGrantId == null
            ? adjudicator ? PUSH_QUALITY_ADJUDICATE : PUSH_QUALITY_ANNOTATE
            : PUSH_QUALITY_GOLDEN_CURATE;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission)
                .thenReturn(identity))
            .flatMap(identity -> {
                String token = UUID.randomUUID() + "." + UUID.randomUUID();
                Instant now = clock.instant();
                UUID actor = actorUserId(identity);
                return annotations.claim(
                        new PushGoldenDatasetAnnotationPort.ClaimAssignment(
                            projectId, goldenDatasetId, actor, adjudicator,
                            sha256(token), LEASE, now, aiPrincipalGrantId
                        )
                    )
                    .flatMap(assignment -> {
                        boolean actualAdjudicator = "ADJUDICATOR".equals(
                            assignment.role()
                        );
                        if (actualAdjudicator != adjudicator) {
                            return Mono.error(new PushQualityFailure(
                                PRECONDITION_FAILED,
                                "GOLDEN_DATASET_ASSIGNMENT_ROLE_MISMATCH"
                            ));
                        }
                        return actualAdjudicator
                            ? annotations.primaryVotesForAdjudication(
                            projectId, goldenDatasetId,
                            assignment.unitId(), assignment.id(),
                            assignment.actorUserId(), now
                        ).collectList().flatMap(votes ->
                                                validPrimaryVotes(votes)
                                                ? blind(assignment, token, votes)
                                                : Mono.error(new PushQualityFailure(
                                                    PRECONDITION_FAILED,
                                                    "GOLDEN_DATASET_PRIMARY_VOTES_INVALID"
                                                )))
                            : blind(assignment, token, List.of());
                    });
            });
    }

    public Mono<PushGoldenDatasetAnnotationPort.VoteResult> submit(
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        boolean adjudication,
        long expectedAssignmentRevision,
        String leaseToken,
        String label,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        return submit(
            projectId, goldenDatasetId, unitId, adjudication,
            expectedAssignmentRevision, leaseToken, label, rationale,
            idempotencyKey, correlationId, null
        );
    }

    public Mono<PushGoldenDatasetAnnotationPort.VoteResult> submit(
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        boolean adjudication,
        long expectedAssignmentRevision,
        String leaseToken,
        String label,
        String rationale,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || unitId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_VOTE_SCOPE_INVALID"
            ));
        }
        String normalizedLabel = label == null ? ""
            : label.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PASS", "FAIL").contains(normalizedLabel)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_VOTE_LABEL_INVALID"
            ));
        }
        String normalizedRationale = rationale == null ? ""
            : rationale.trim();
        if (normalizedRationale.isEmpty()
            || normalizedRationale.length() > 2000) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_VOTE_RATIONALE_REQUIRED"
            ));
        }
        if (expectedAssignmentRevision < 1 || leaseToken == null
            || leaseToken.isBlank()) {
            return Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED,
                "GOLDEN_DATASET_LEASE_AND_IF_MATCH_REQUIRED"
            ));
        }
        String keyHash = keyHash(idempotencyKey);
        String permission = aiExecution == null
            ? adjudication ? PUSH_QUALITY_ADJUDICATE
              : PUSH_QUALITY_ANNOTATE
            : PUSH_QUALITY_GOLDEN_CURATE;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission)
                .thenReturn(identity))
            .flatMap(identity -> {
                UUID actor = actorUserId(identity);
                Map<String, Object> request = new LinkedHashMap<>();
                request.put("schemaVersion",
                    "push-quality-golden-dataset-vote-command-v1");
                request.put("goldenDatasetId", goldenDatasetId);
                request.put("unitId", unitId);
                if (aiExecution == null) {
                    request.put("actorUserId", actor);
                } else {
                    request.put(
                        "principalGrantId", aiExecution.principalGrantId()
                    );
                }
                request.put("adjudication", adjudication);
                request.put("expectedAssignmentRevision",
                    expectedAssignmentRevision);
                request.put("label", normalizedLabel);
                request.put("rationale", normalizedRationale);
                request.put("idempotencyKeyHash", keyHash);
                String requestFingerprint = canonicalizer.sha256(request);
                UUID voteId = PushStableIds.forFact(
                    unitId, "golden-dataset-vote",
                    (aiExecution == null ? actor
                        : aiExecution.principalGrantId()) + ":" + keyHash
                );
                return annotations.submit(
                        new PushGoldenDatasetAnnotationPort.SubmitVote(
                            voteId, projectId, goldenDatasetId, unitId, actor,
                            adjudication, expectedAssignmentRevision,
                            sha256(leaseToken), normalizedLabel,
                            normalizedRationale, requestFingerprint, keyHash,
                            correlationId == null ? UUID.randomUUID()
                                : correlationId,
                            clock.instant(), aiExecution
                        )
                    )
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED,
                        "GOLDEN_DATASET_ASSIGNMENT_STALE_OR_CONFLICT"
                    )));
            });
    }

    public Mono<PushGoldenDatasetAnnotationPort.ReadinessResult>
    assessReadiness(
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId,
        long expectedDatasetRevision,
        long expectedWaveRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        return assessReadiness(
            projectId, goldenDatasetId, waveId, expectedDatasetRevision,
            expectedWaveRevision, idempotencyKey, correlationId, null
        );
    }

    public Mono<PushGoldenDatasetAnnotationPort.ReadinessResult>
    assessReadiness(
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId,
        long expectedDatasetRevision,
        long expectedWaveRevision,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || waveId == null
            || expectedDatasetRevision < 1 || expectedWaveRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_READINESS_REQUEST_INVALID"
            ));
        }
        String keyHash = keyHash(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_GOLDEN_CURATE
            ).thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                    annotations.findContext(projectId, goldenDatasetId)
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                        ))),
                    annotations.findWave(
                        projectId, goldenDatasetId, waveId
                    ).switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "GOLDEN_DATASET_WAVE_NOT_FOUND"
                    ))),
                    annotations.listObservations(
                        projectId, goldenDatasetId
                    ).collectList()
                )
                .flatMap(parts -> assess(
                    identity, parts.getT1(), parts.getT2(), parts.getT3(),
                    expectedDatasetRevision, expectedWaveRevision, keyHash,
                    correlationId, aiExecution
                )));
    }

    // Internal worker reuses these exact gates after verifying the persisted owner/actor in one transaction.
    Mono<PushGoldenDatasetAnnotationPort.ReadinessResult> assess(
        PushActor identity,
        PushGoldenDatasetAnnotationPort.DatasetContext context,
        PushGoldenDatasetAnnotationPort.Wave wave,
        List<PushGoldenDatasetAnnotationPort.Observation> observations,
        long expectedDatasetRevision,
        long expectedWaveRevision,
        String keyHash,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        Set<String> reasons = new LinkedHashSet<>();
        long waveFinalized = observations.stream()
            .filter(row -> row.waveId().equals(wave.id()))
            .filter(row -> "ADJUDICATED".equals(row.assignmentState()))
            .count();
        if (waveFinalized != wave.selectedSize()) {
            reasons.add("ANNOTATION_QUEUE_NOT_CLOSED");
        }
        int positives = 0;
        int negatives = 0;
        List<List<String>> ratings = new ArrayList<>();
        Map<String, Integer> sliceCounts = new LinkedHashMap<>();
        for (var row : observations) {
            if (!"ADJUDICATED".equals(row.assignmentState())
                || row.finalLabel() == null
                || row.reviewerALabel() == null
                || row.reviewerBLabel() == null) {
                reasons.add("DOUBLE_BLIND_ORACLE_INCOMPLETE");
                continue;
            }
            ratings.add(List.of(
                row.reviewerALabel(), row.reviewerBLabel()
            ));
            if ("PASS".equals(row.finalLabel())) positives++;
            else if ("FAIL".equals(row.finalLabel())) negatives++;
            jsonStrings(row.sliceCodes()).forEach(slice ->
                sliceCounts.merge(slice, 1, Integer::sum));
        }
        int labeled = ratings.size();
        int minimumSlice = sliceCounts.values().stream()
            .mapToInt(Integer::intValue).min().orElse(0);
        ReliabilityEstimate agreement = statistics.krippendorffNominal(
            ratings, AGREEMENT_BOOTSTRAP_REPLICATIONS,
            AGREEMENT_CONFIDENCE_LEVEL, seed(context.id(), wave.id())
        );
        Double alpha = agreement.alpha();
        Double alphaLower = agreement.confidenceInterval().lower();
        Double halfWidth = alphaLower == null
            || agreement.confidenceInterval().upper() == null ? null
            : (agreement.confidenceInterval().upper() - alphaLower) / 2.0;
        if (labeled < context.requiredTarget()) {
            reasons.add("REQUIRED_TARGET_NOT_REACHED");
        }
        if (positives < MINIMUM_POSITIVE) {
            reasons.add("ORACLE_POSITIVE_MINIMUM_NOT_REACHED");
        }
        if (negatives < MINIMUM_NEGATIVE) {
            reasons.add("ORACLE_NEGATIVE_MINIMUM_NOT_REACHED");
        }
        if (minimumSlice < MINIMUM_SLICE) {
            reasons.add("MANDATORY_SLICE_MINIMUM_NOT_REACHED");
        }
        if (alphaLower == null || alphaLower < MINIMUM_ALPHA_LOWER) {
            reasons.add("AGREEMENT_LOWER_BOUND_NOT_REACHED");
        }
        if (halfWidth == null
            || halfWidth > MAXIMUM_ALPHA_CI_HALF_WIDTH) {
            reasons.add("AGREEMENT_INTERVAL_TOO_WIDE");
        }
        String status = reasons.isEmpty() ? "READY"
            : "INSUFFICIENT_EVIDENCE";
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-readiness-v1");
        snapshot.put("projectId", context.projectId());
        snapshot.put("goldenDatasetId", context.id());
        snapshot.put("evaluatorCode", context.evaluatorCode());
        snapshot.put("waveId", wave.id());
        snapshot.put("waveNumber", wave.waveNumber());
        snapshot.put("requiredTarget", context.requiredTarget());
        snapshot.put("labeledCount", labeled);
        snapshot.put("oraclePositiveCount", positives);
        snapshot.put("oracleNegativeCount", negatives);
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
        String assessmentHash = canonicalizer.sha256(node);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion",
            "push-quality-golden-dataset-readiness-command-v1");
        request.put("goldenDatasetId", context.id());
        request.put("waveId", wave.id());
        request.put("expectedDatasetRevision", expectedDatasetRevision);
        request.put("expectedWaveRevision", expectedWaveRevision);
        request.put("assessmentHash", assessmentHash);
        request.put("idempotencyKeyHash", keyHash);
        String requestFingerprint = canonicalizer.sha256(request);
        UUID assessmentId = PushStableIds.forFact(
            context.id(), "golden-dataset-readiness", keyHash
        );
        return annotations.assessReadiness(
                new PushGoldenDatasetAnnotationPort.AssessReadiness(
                    assessmentId,
                    PushStableIds.forFact(
                        assessmentId, "golden-dataset-event",
                        "READINESS_ASSESSED"
                    ),
                    context.projectId(), context.id(),
                    context.evaluatorCode(), wave.id(),
                    expectedDatasetRevision, expectedWaveRevision, status,
                    context.requiredTarget(), labeled, positives, negatives,
                    minimumSlice, alpha, alphaLower, halfWidth,
                    mapper.valueToTree(List.copyOf(reasons)), node,
                    assessmentHash, requestFingerprint, keyHash,
                    actor(identity), actorUserId(identity),
                    correlationId == null ? UUID.randomUUID()
                        : correlationId,
                    clock.instant(), aiExecution
                )
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_READINESS_CONFLICT_OR_STALE"
            )));
    }

    private Mono<BlindAssignment> blind(
        PushGoldenDatasetAnnotationPort.Assignment assignment,
        String token,
        List<PushGoldenDatasetAnnotationPort.PrimaryVote> votes
    ) {
        boolean blind = !"ADJUDICATOR".equals(assignment.role());
        return blindInput(assignment)
            .map(content -> new BlindAssignment(
                assignment.id(), assignment.unitId(), assignment.waveId(),
                assignment.goldenDatasetId(), assignment.evaluatorCode(),
                assignment.role(), assignment.aggregateRevision(), token,
                assignment.leaseExpiresAt(), content,
                "Оцените только критерий " + assignment.evaluatorCode()
                    + ". Не пытайтесь угадывать ответ модели.",
                blind ? "ASSIGNED" : "DISAGREEMENT", votes,
                assignment.completedByActor(), assignment.totalInDataset(),
                blind
            ));
    }

    private Mono<String> blindInput(PushGoldenDatasetAnnotationPort.Assignment assignment) {
        var source = assignment.executionSource();
        if (source == null) return artifacts.readGoldenDatasetSource(
            assignment.projectId(), assignment.goldenDatasetId(),
            assignment.sourceItemId(),
            assignment.artifactLocator()
        ).map(PushGoldenDatasetAnnotationService::preview);
        return Mono.defer(() -> {
            requireExecutionSourceLive(assignment);
            return artifacts.readGoldenExecutionCandidate(assignment.projectId(), assignment.goldenDatasetId(),
                source.candidateId(), assignment.artifactLocator()).map(bytes -> {
                requireExecutionSourceLive(assignment);
                var input = com.svedentsov.qa.pushquality.application.PushGoldenExecutionBlindInput
                    .decode(bytes, source.artifactHash());
                // The decoder binds input fields only, never authorOnly/provenance/oracle.
                return java.util.stream.Stream.of(input.title(), input.body(), input.campaignContext(),
                        input.insightTitle(), input.insightDescription()).filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.joining("\n\n"));
            });
        });
    }

    private void requireExecutionSourceLive(PushGoldenDatasetAnnotationPort.Assignment assignment) {
        if (!assignment.executionSource().expiresAt().isAfter(clock.instant())
            || !assignment.leaseExpiresAt().isAfter(clock.instant())) {
            throw new PushQualityFailure(com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT,
                "GOLDEN_EXECUTION_ASSIGNMENT_EXPIRED");
        }
    }

    private static boolean validPrimaryVotes(
        List<PushGoldenDatasetAnnotationPort.PrimaryVote> votes
    ) {
        if (votes == null || votes.size() != 2) return false;
        Set<String> roles = votes.stream()
            .map(PushGoldenDatasetAnnotationPort.PrimaryVote::role)
            .collect(java.util.stream.Collectors.toSet());
        Set<String> labels = votes.stream()
            .map(PushGoldenDatasetAnnotationPort.PrimaryVote::label)
            .collect(java.util.stream.Collectors.toSet());
        return roles.equals(Set.of("REVIEWER_A", "REVIEWER_B"))
            && labels.size() == 2
            && votes.stream().allMatch(vote -> vote.rationale() != null
            && !vote.rationale().isBlank()
            && vote.submittedAt() != null);
    }

    private static Set<String> jsonStrings(JsonNode values) {
        if (values == null || !values.isArray()) return Set.of();
        Set<String> result = new LinkedHashSet<>();
        values.forEach(value -> {
            String code = value.asText("").trim().toUpperCase(Locale.ROOT);
            if (!code.isEmpty()) result.add(code);
        });
        return Set.copyOf(result);
    }

    private static String preview(NormalizedContent content) {
        StringBuilder value = new StringBuilder(content.title())
            .append("\n\n").append(content.description());
        if (content.hasInsight()) {
            value.append("\n\nInsight: ").append(content.insightTitle())
                .append("\n").append(content.insightDescription());
        }
        return value.toString();
    }

    private static long seed(UUID datasetId, UUID waveId) {
        return datasetId.getMostSignificantBits()
            ^ datasetId.getLeastSignificantBits()
            ^ waveId.getMostSignificantBits()
            ^ waveId.getLeastSignificantBits();
    }

    private static String keyHash(String value) {
        String key = value == null ? "" : value.trim();
        if (key.length() < 16 || key.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return sha256(key);
    }

    private static String sha256(String value) {
        return PushEvaluatorQualityPolicyService.sha256Text(value);
    }

    private static String actor(PushActor identity) {
        return actorUserId(identity).toString();
    }

    private static UUID actorUserId(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()
            || identity.userId() == null) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_DATASET_ACTOR_REQUIRED"
            );
        }
        try {
            return UUID.fromString(identity.userId().trim());
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"
            );
        }
    }
}
