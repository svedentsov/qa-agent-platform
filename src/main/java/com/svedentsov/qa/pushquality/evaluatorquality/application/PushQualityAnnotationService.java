package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.Assignment;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.Batch;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.CreateBatch;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.CreateCorrection;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.FreezeFrame;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.BindScreeningRun;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.ScreeningSlot;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.ScreeningSlotSpec;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.SelectSample;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.MaterializedItem;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.PublishRevision;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.PrimaryVote;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.SubmitVote;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.VoteResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualitySamplingService.Sample;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationPilotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationRole;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ADJUDICATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ANNOTATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

@Service
public final class PushQualityAnnotationService {

    private static final Duration LEASE = Duration.ofMinutes(15);
    private static final String RETENTION_POLICY =
        "push-quality-production-monitoring-retention-v1";
    private static final Duration RAW_CONTENT_RETENTION = Duration.ofDays(365);

    public record BlindAssignment(
        UUID assignmentId,
        UUID annotationUnitId,
        UUID batchId,
        String mode,
        long assignmentRevision,
        String leaseToken,
        Instant leaseExpiresAt,
        String inputPreview,
        String rubric,
        String state,
        List<PrimaryVote> primaryVotes,
        int progress,
        int total,
        boolean blind
    ) {
        public BlindAssignment {
            primaryVotes = List.copyOf(primaryVotes);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushQualityAnnotationPort annotations;
    private final PushEvaluatorQualityPilotPort pilots;
    private final PushEvaluatorQualityComparisonPort comparisons;
    private final PushDatasetTestRunService datasetRuns;
    private final PushArtifactStorePort artifacts;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushQualitySamplingService sampling;
    private final Clock clock;

    @Autowired
    public PushQualityAnnotationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushQualityAnnotationPort annotations,
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityComparisonPort comparisons,
        PushDatasetTestRunService datasetRuns,
        PushArtifactStorePort artifacts,
        ObjectMapper mapper
    ) {
        this(projects, permissions, annotations, pilots, comparisons,
            datasetRuns, artifacts, mapper, Clock.systemUTC());
    }

    PushQualityAnnotationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushQualityAnnotationPort annotations,
        PushEvaluatorQualityPilotPort pilots,
        PushEvaluatorQualityComparisonPort comparisons,
        PushDatasetTestRunService datasetRuns,
        PushArtifactStorePort artifacts,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.annotations = Objects.requireNonNull(annotations, "annotations");
        this.pilots = Objects.requireNonNull(pilots, "pilots");
        this.comparisons = Objects.requireNonNull(comparisons, "comparisons");
        this.datasetRuns = Objects.requireNonNull(datasetRuns, "datasetRuns");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.sampling = new PushQualitySamplingService();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Flux<Batch> list(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenMany(annotations.list(projectId));
    }

    public Mono<Batch> create(
        UUID projectId,
        String evaluatorCode,
        UUID pilotSnapshotId,
        String idempotencyKey,
        UUID correlationId
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (pilotSnapshotId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_PILOT_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).thenReturn(identity))
            .flatMap(identity -> pilots.find(projectId, pilotSnapshotId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "ANNOTATION_PILOT_NOT_FOUND"
                )))
                .flatMap(pilot -> {
                    if (!evaluator.equals(pilot.evaluatorCode())) {
                        return Mono.error(new PushQualityFailure(
                            NOT_FOUND, "ANNOTATION_PILOT_NOT_FOUND"
                        ));
                    }
                    if (!pilotReady(pilot)) {
                        return Mono.error(new PushQualityFailure(
                            UNPROCESSABLE_ENTITY,
                            "ANNOTATION_PILOT_NOT_READY"
                        ));
                    }
                    Instant now = Instant.now(clock);
                    String actor = actor(identity);
                    String requestHash = canonicalizer.sha256(Map.of(
                        "command", "ANNOTATION_BATCH_CREATE",
                        "projectId", projectId,
                        "evaluatorCode", evaluator,
                        "pilotSnapshotId", pilot.id(),
                        "pilotSnapshotHash", pilot.snapshotHash(),
                        "retentionPolicy", RETENTION_POLICY
                    ));
                    return annotations.create(new CreateBatch(
                            UUID.randomUUID(), projectId, evaluator, pilot.id(),
                            RETENTION_POLICY, now.plus(RAW_CONTENT_RETENTION), actor,
                            keyHash(idempotencyKey), requestHash,
                            correlationId == null ? UUID.randomUUID() : correlationId,
                            now
                        ))
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "ANNOTATION_BATCH_CREATE_IDEMPOTENCY_CONFLICT"
                        )));
                }));
    }

    public Mono<Batch> freeze(
        UUID projectId,
        UUID batchId,
        UUID sourceRunId,
        UUID profilePublicationId,
        UUID baselineVersionId,
        UUID candidateVersionId,
        long deterministicSeed,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (sourceRunId == null || profilePublicationId == null
            || candidateVersionId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "SCREENING_EXACT_LINEAGE_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).then(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE))
                .thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                annotations.find(projectId, batchId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "ANNOTATION_BATCH_NOT_FOUND"
                    ))),
                annotations.loadFrame(projectId, sourceRunId).collectList()
            ).flatMap(parts -> {
                Batch batch = parts.getT1();
                List<PushQualityAnnotationPort.FrameUnit> frame = parts.getT2();
                if (batch.status()
                    != com.svedentsov.qa.pushquality.evaluatorquality.domain
                        .PushEvaluatorQualityContracts.AnnotationBatchStatus.DRAFT) {
                    return Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED, "ANNOTATION_BATCH_NOT_DRAFT"
                    ));
                }
                if (frame.isEmpty()) {
                    return Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "ANNOTATION_SAMPLING_FRAME_EMPTY_OR_SOURCE_UNAVAILABLE"
                    ));
                }
                return comparisons.findVersion(
                        batch.evaluatorCode(), candidateVersionId
                    )
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "SCREENING_CANDIDATE_VERSION_NOT_FOUND"
                    )))
                    .flatMap(candidate -> resolveOptionalVersion(
                            batch.evaluatorCode(), baselineVersionId
                        ).flatMap(baseline -> {
                Map<String, Object> frameSnapshot = Map.of(
                    "version", "annotation-frame-v1",
                    "sourceRunId", sourceRunId,
                    "eligibleRows", frame.size(),
                    "rowDigests", frame.stream().map(unit -> Map.of(
                        "sourceRowId", unit.sourceRowId(),
                        "inputHash", unit.frozenInputHash(),
                        "stratum", unit.stratum(),
                        "clusterId", unit.clusterId()
                    )).toList()
                );
                String frameJson = canonicalizer.canonicalJson(frameSnapshot);
                String frameHash = canonicalizer.sha256(frameSnapshot);
                UUID screeningDatasetId = deterministicScreeningId(
                    "dataset", batch.id()
                );
                UUID screeningRevisionId = deterministicScreeningId(
                    "revision", batch.id()
                );
                String actor = actor(identity);
                Instant now = Instant.now(clock);
                List<ScreeningSlotSpec> slots = new java.util.ArrayList<>();
                baseline.ifPresent(version -> slots.add(screeningSlot(
                    batch, "BASELINE", version, screeningDatasetId,
                    screeningRevisionId, frameHash
                )));
                slots.add(screeningSlot(
                    batch, "CANDIDATE", candidate, screeningDatasetId,
                    screeningRevisionId, frameHash
                ));
                String requestHash = canonicalizer.sha256(Map.of(
                    "command", "ANNOTATION_SCREENING_FREEZE",
                    "batchId", batchId,
                    "frameHash", frameHash,
                    "samplingSeed", deterministicSeed,
                    "screeningSlots", slots
                ));
                return annotations.freezeAndReserveScreening(new FreezeFrame(
                        projectId, batchId, batch.evaluatorCode(), sourceRunId,
                        screeningDatasetId, screeningRevisionId,
                        profilePublicationId, deterministicSeed,
                        frameJson, frameHash, frame, slots, actor,
                        keyHash(idempotencyKey), requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        now
                    ))
                    .flatMap(frozen -> launchScreeningRuns(
                        projectId, batchId, now
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "ANNOTATION_FREEZE_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                    )))
                    .onErrorMap(IllegalArgumentException.class, failure ->
                        new PushQualityFailure(
                            UNPROCESSABLE_ENTITY, failure.getMessage(), failure
                        ));
                        }));
            }));
    }

    private static UUID deterministicScreeningId(String kind, UUID batchId) {
        return UUID.nameUUIDFromBytes(
            ("annotation-screening-" + kind + ":" + batchId)
                .getBytes(StandardCharsets.UTF_8)
        );
    }

    private Mono<Optional<EvaluatorVersionRef>> resolveOptionalVersion(
        String evaluatorCode,
        UUID versionId
    ) {
        return versionId == null
            ? Mono.just(Optional.empty())
            : comparisons.findVersion(evaluatorCode, versionId)
                .map(Optional::of)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    UNPROCESSABLE_ENTITY,
                    "SCREENING_BASELINE_VERSION_NOT_FOUND"
                )));
    }

    private ScreeningSlotSpec screeningSlot(
        Batch batch,
        String side,
        EvaluatorVersionRef version,
        UUID datasetId,
        UUID revisionId,
        String frameHash
    ) {
        Map<String, Object> request = Map.of(
            "contractVersion", "annotation-screening-slot-v1",
            "batchId", batch.id(),
            "side", side,
            "datasetId", datasetId,
            "revisionId", revisionId,
            "evaluatorVersionId", version.versionId(),
            "artifactDigest", version.artifactDigest(),
            "frameHash", frameHash
        );
        return new ScreeningSlotSpec(
            side, version, canonicalizer.sha256(request),
            PushEvaluatorQualityPolicyService.sha256Text(
                "annotation-screening:" + batch.id() + ":" + side + ":"
                    + version.versionId() + ":" + revisionId
            )
        );
    }

    private Mono<Batch> launchScreeningRuns(
        UUID projectId,
        UUID batchId,
        Instant now
    ) {
        return annotations.screeningSlots(projectId, batchId)
            .concatMap(slot -> {
                if (!"RESERVED".equals(slot.status()) || slot.testRunId() != null) {
                    return Mono.just(slot);
                }
                String launchKey = "annotation-screening-v1-" + slot.id();
                return datasetRuns.launchExactSingleEvaluator(
                        projectId, slot.datasetId(), launchKey,
                        new ExactSingleEvaluatorLaunchRequest(
                            slot.datasetRevisionId(), slot.profilePublicationId(),
                            new EvaluatorVersionSelection(
                                slot.evaluatorCode(), slot.version().versionId()
                            )
                        )
                    )
                    .flatMap(run -> annotations.bindScreeningRun(
                        new BindScreeningRun(
                            projectId, batchId, slot.id(), run.id(),
                            slot.aggregateRevision(), slot.fencingToken(), now
                        )
                    ));
            })
            .then(annotations.find(projectId, batchId));
    }

    public Mono<Batch> reconcileScreening(
        UUID projectId,
        UUID batchId,
        String idempotencyKey,
        UUID correlationId
    ) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).thenReturn(identity))
            .flatMap(identity -> annotations.refreshScreening(
                    projectId, batchId, Instant.now(clock)
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "ANNOTATION_BATCH_NOT_FOUND"
                )))
                .flatMap(batch -> annotations.screeningSlots(projectId, batchId)
                    .collectList()
                    .flatMap(slots -> {
                        if (slots.stream().anyMatch(slot ->
                            "FAILED".equals(slot.status()))) {
                            return Mono.error(new PushQualityFailure(
                                UNPROCESSABLE_ENTITY,
                                "ANNOTATION_SCREENING_RUN_FAILED"
                            ));
                        }
                        if (batch.status()
                            != com.svedentsov.qa.pushquality.evaluatorquality.domain
                                .PushEvaluatorQualityContracts
                                .AnnotationBatchStatus.SCREENING
                            || slots.isEmpty()
                            || slots.stream().anyMatch(slot ->
                                !"COMPLETED".equals(slot.status()))) {
                            return Mono.just(batch);
                        }
                        return selectScreenedSample(
                            identity, batch, slots, idempotencyKey,
                            correlationId
                        );
                    })));
    }

    private Mono<Batch> selectScreenedSample(
        RequestIdentity identity,
        Batch batch,
        List<ScreeningSlot> slots,
        String idempotencyKey,
        UUID correlationId
    ) {
        return annotations.loadScreenedFrame(batch.projectId(), batch.id())
            .collectList()
            .flatMap(frame -> {
                if (frame.isEmpty() || batch.samplingSeed() == null) {
                    return Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "ANNOTATION_SCREENING_PREDICTIONS_INCOMPLETE"
                    ));
                }
                int target = Math.min(
                    batch.targetSize() == null ? frame.size() : batch.targetSize(),
                    frame.size()
                );
                Sample sample = sampling.select(frame, target, batch.samplingSeed());
                Map<String, Object> manifest = Map.of(
                    "version", "annotation-probability-sample-v2",
                    "seed", batch.samplingSeed(),
                    "method", sample.method(),
                    "rngVersion", sample.rngVersion(),
                    "frameByStratum", sample.frameByStratum(),
                    "sampleByStratum", sample.sampleByStratum(),
                    "screeningSlots", slots.stream().map(slot -> Map.of(
                        "side", slot.side(),
                        "runId", slot.testRunId(),
                        "requestFingerprint", slot.requestFingerprint()
                    )).toList(),
                    "units", sample.units().stream().map(unit -> Map.of(
                        "sourceRowId", unit.unit().sourceRowId(),
                        "ordinal", unit.ordinal(),
                        "inclusionProbability", unit.inclusionProbability(),
                        "stratum", unit.unit().stratum(),
                        "samplingUnitId", unit.unit().samplingUnitId(),
                        "clusterId", unit.unit().clusterId()
                    )).toList()
                );
                String manifestJson = canonicalizer.canonicalJson(manifest);
                String sampleHash = canonicalizer.sha256(manifest);
                String designDigest = canonicalizer.sha256(Map.of(
                    "method", sample.method(),
                    "rngVersion", sample.rngVersion(),
                    "frameByStratum", sample.frameByStratum(),
                    "sampleByStratum", sample.sampleByStratum(),
                    "screeningFingerprints", slots.stream()
                        .map(ScreeningSlot::requestFingerprint).toList()
                ));
                String actor = actor(identity);
                String requestHash = canonicalizer.sha256(Map.of(
                    "command", "ANNOTATION_SAMPLE_SELECT",
                    "batchId", batch.id(),
                    "sampleHash", sampleHash,
                    "designDigest", designDigest
                ));
                return annotations.selectSample(new SelectSample(
                        batch.projectId(), batch.id(), batch.evaluatorCode(),
                        manifestJson, sampleHash, designDigest, sample.units(),
                        actor, keyHash(idempotencyKey), requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        Instant.now(clock)
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "ANNOTATION_SAMPLE_SELECTION_CONFLICT"
                    )));
            });
    }

    public Mono<Batch> correct(
        UUID projectId,
        UUID sourceBatchId,
        UUID pilotSnapshotId,
        String reason,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (pilotSnapshotId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_PILOT_REQUIRED"
            ));
        }
        String normalizedReason = reason == null ? "" : reason.trim();
        if (normalizedReason.length() < 8 || normalizedReason.length() > 2000) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_CORRECTION_REASON_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                annotations.find(projectId, sourceBatchId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "ANNOTATION_BATCH_NOT_FOUND"
                    ))),
                pilots.find(projectId, pilotSnapshotId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "ANNOTATION_PILOT_NOT_FOUND"
                    )))
            ).flatMap(parts -> {
                Batch source = parts.getT1();
                var pilot = parts.getT2();
                if (!source.evaluatorCode().equals(pilot.evaluatorCode())
                    || !source.policyVersionId().equals(pilot.policyVersionId())) {
                    return Mono.error(new PushQualityFailure(
                        NOT_FOUND, "ANNOTATION_PILOT_NOT_FOUND"
                    ));
                }
                if (!pilotReady(pilot)) {
                    return Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY, "ANNOTATION_PILOT_NOT_READY"
                    ));
                }
                String actor = actor(identity);
                String requestHash = canonicalizer.sha256(Map.of(
                    "command", "ANNOTATION_BATCH_CORRECT",
                    "sourceBatchId", sourceBatchId,
                    "pilotSnapshotId", pilotSnapshotId,
                    "pilotSnapshotHash", pilot.snapshotHash(),
                    "reason", normalizedReason
                ));
                return annotations.createCorrection(new CreateCorrection(
                        UUID.randomUUID(), projectId, sourceBatchId,
                        pilotSnapshotId, normalizedReason, actor,
                        keyHash(idempotencyKey),
                        requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        Instant.now(clock)
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "ANNOTATION_CORRECTION_CONFLICT_OR_SOURCE_NOT_PUBLISHED"
                    )));
            }));
    }

    public Mono<BlindAssignment> claim(
        UUID projectId,
        UUID batchId,
        boolean adjudicator
    ) {
        String permission = adjudicator
            ? PUSH_QUALITY_ADJUDICATE : PUSH_QUALITY_ANNOTATE;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity))
            .flatMap(identity -> {
                String token = UUID.randomUUID() + "." + UUID.randomUUID();
                Instant now = Instant.now(clock);
                return annotations.claim(new PushQualityAnnotationPort.ClaimAssignment(
                        projectId, batchId, actor(identity), adjudicator,
                        PushEvaluatorQualityPolicyService.sha256Text(token),
                        LEASE, now
                    ))
                    .flatMap(assignment -> {
                        boolean assignmentIsAdjudicator = assignment.role()
                            == AnnotationRole.ADJUDICATOR;
                        if (assignmentIsAdjudicator != adjudicator) {
                            return Mono.error(new PushQualityFailure(
                                PRECONDITION_FAILED,
                                "ANNOTATION_ASSIGNMENT_ROLE_MISMATCH"
                            ));
                        }
                        return assignmentIsAdjudicator
                            ? annotations.primaryVotesForAdjudication(
                                projectId, assignment.unitId(),
                                assignment.assignmentId(), assignment.actorId(), now
                            )
                            .collectList()
                            .flatMap(primaryVotes -> validPrimaryVotes(primaryVotes)
                                ? blind(assignment, token, primaryVotes)
                                : Mono.error(new PushQualityFailure(
                                    PRECONDITION_FAILED,
                                    "ADJUDICATION_PRIMARY_VOTES_NOT_EXACT"
                                )))
                            : blind(assignment, token, List.of());
                    });
            });
    }

    public Mono<VoteResult> submit(
        UUID projectId,
        UUID unitId,
        boolean adjudication,
        long expectedRevision,
        String leaseToken,
        String label,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        String normalizedLabel = label == null
            ? "" : label.trim().toUpperCase(Locale.ROOT);
        if (!List.of("PASS", "FAIL", "ABSTAIN").contains(normalizedLabel)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_LABEL_INVALID"
            ));
        }
        String normalizedRationale = rationale == null ? "" : rationale.trim();
        if (normalizedRationale.isEmpty() || normalizedRationale.length() > 2000) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "ANNOTATION_RATIONALE_REQUIRED"
            ));
        }
        if (expectedRevision < 1 || leaseToken == null || leaseToken.isBlank()) {
            return Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED, "ANNOTATION_LEASE_AND_IF_MATCH_REQUIRED"
            ));
        }
        String permission = adjudication
            ? PUSH_QUALITY_ADJUDICATE : PUSH_QUALITY_ANNOTATE;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity))
            .flatMap(identity -> {
                String actor = actor(identity);
                String requestHash = canonicalizer.sha256(Map.of(
                    "command", adjudication ? "ADJUDICATE" : "VOTE",
                    "unitId", unitId,
                    "actor", actor,
                    "assignmentRevision", expectedRevision,
                    "label", normalizedLabel,
                    "rationale", normalizedRationale
                ));
                return annotations.submit(new SubmitVote(
                        projectId, unitId, actor, adjudication, expectedRevision,
                        PushEvaluatorQualityPolicyService.sha256Text(leaseToken),
                        normalizedLabel, normalizedRationale,
                        keyHash(idempotencyKey), requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        Instant.now(clock)
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED,
                        "ANNOTATION_ASSIGNMENT_STALE_EXPIRED_OR_IDEMPOTENCY_CONFLICT"
                    )));
            });
    }

    public Mono<Batch> publish(
        UUID projectId,
        UUID batchId,
        String idempotencyKey,
        UUID correlationId
    ) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).thenReturn(identity))
            .flatMap(identity -> annotations.find(projectId, batchId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "ANNOTATION_BATCH_NOT_FOUND"
                )))
                .flatMap(batch -> annotations.publishableUnits(projectId, batchId)
                .concatMap(unit -> artifacts.readContentRevision(
                        projectId, unit.sourceRunId(), unit.encryptedArtifactLocator()
                    )
                    .map(content -> new MaterializedItem(
                        unit.unitId(), "Production row " + unit.ordinal(),
                        content.title(), content.description(), unit.label()
                    )))
                .collectList()
                .flatMap(items -> {
                    if (items.isEmpty()) {
                        return Mono.error(new PushQualityFailure(
                            UNPROCESSABLE_ENTITY,
                            "ANNOTATION_BATCH_NOT_READY_TO_PUBLISH"
                        ));
                    }
                    String actor = actor(identity);
                    UUID datasetId = batch.correctionOfDatasetId() == null
                        ? UUID.randomUUID() : batch.correctionOfDatasetId();
                    UUID revisionId = UUID.randomUUID();
                    String contentHash = canonicalizer.sha256(Map.of(
                        "version", "production-monitoring-revision-v1",
                        "batchId", batchId,
                        "correctionOfRevisionId",
                        batch.correctionOfRevisionId() == null
                            ? "NONE" : batch.correctionOfRevisionId(),
                        "items", items
                    ));
                    String requestHash = canonicalizer.sha256(Map.of(
                        "command", "ANNOTATION_BATCH_PUBLISH",
                        "batchId", batchId,
                        "contentHash", contentHash
                    ));
                    return annotations.publish(new PublishRevision(
                            projectId, batchId, datasetId, revisionId, items,
                            contentHash, actor, keyHash(idempotencyKey),
                            requestHash,
                            correlationId == null ? UUID.randomUUID() : correlationId,
                            Instant.now(clock)
                        ))
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "ANNOTATION_PUBLISH_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                        )));
                })));
    }

    private Mono<BlindAssignment> blind(
        Assignment assignment,
        String token,
        List<PrimaryVote> primaryVotes
    ) {
        boolean blind = assignment.role() != AnnotationRole.ADJUDICATOR;
        return readAssignmentContent(assignment)
            .map(content -> new BlindAssignment(
                assignment.assignmentId(), assignment.unitId(),
                assignment.batchId(), assignment.role().name(),
                assignment.aggregateRevision(), token,
                assignment.leaseExpiresAt(), preview(content),
                "Оцените только критерий " + assignment.evaluatorCode()
                    + ". Не пытайтесь угадать ответ модели.",
                blind ? "ASSIGNED" : "DISAGREEMENT", primaryVotes,
                assignment.completedByActor(), assignment.totalInBatch(), blind
            ));
    }

    private Mono<NormalizedContent> readAssignmentContent(
        Assignment assignment
    ) {
        boolean golden = assignment.goldenProgramId() != null
            || assignment.goldenSourceItemId() != null;
        if (golden) {
            if (assignment.goldenProgramId() == null
                || assignment.goldenSourceItemId() == null
                || assignment.sourceRunId() != null
                || assignment.sourceRowId() != null) {
                return Mono.error(new PushQualityFailure(
                    PRECONDITION_FAILED,
                    "ANNOTATION_ASSIGNMENT_LINEAGE_INVALID"
                ));
            }
            return artifacts.readGoldenSource(
                assignment.projectId(), assignment.goldenProgramId(),
                assignment.goldenSourceItemId(),
                assignment.encryptedArtifactLocator()
            );
        }
        if (assignment.sourceRunId() == null
            || assignment.sourceRowId() == null) {
            return Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED,
                "ANNOTATION_ASSIGNMENT_LINEAGE_INVALID"
            ));
        }
        return artifacts.readContentRevision(
            assignment.projectId(), assignment.sourceRunId(),
            assignment.encryptedArtifactLocator()
        );
    }

    private static boolean validPrimaryVotes(List<PrimaryVote> votes) {
        if (votes == null || votes.size() != 2) return false;
        Set<AnnotationRole> roles = votes.stream()
            .map(PrimaryVote::role).collect(java.util.stream.Collectors.toSet());
        Set<String> labels = votes.stream()
            .map(PrimaryVote::label).collect(java.util.stream.Collectors.toSet());
        return roles.equals(Set.of(AnnotationRole.REVIEWER_A, AnnotationRole.REVIEWER_B))
            && labels.size() == 2
            && votes.stream().allMatch(vote -> vote.label() != null
                && !vote.label().isBlank()
                && vote.rationale() != null && !vote.rationale().isBlank()
                && vote.submittedAt() != null);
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

    private static String keyHash(String value) {
        if (value == null || value.isBlank() || value.length() < 16
            || value.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return PushEvaluatorQualityPolicyService.sha256Text(value.trim());
    }

    private static boolean pilotReady(
        PushEvaluatorQualityPilotPort.Pilot pilot
    ) {
        return pilot.status() == AnnotationPilotStatus.READY
            && pilot.readySnapshot() != null
            && pilot.snapshotHash() != null
            && pilot.sampleSizeMethod() != null
            && pilot.targetSize() != null
            && pilot.readyAt() != null;
    }

    private static String evaluator(String value) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return code;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_ANNOTATION_ACTOR_REQUIRED"
            );
        }
        String actor = identity.userId() == null
            ? identity.username() : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_ANNOTATION_ACTOR_REQUIRED"
            );
        }
        return actor.trim();
    }
}
