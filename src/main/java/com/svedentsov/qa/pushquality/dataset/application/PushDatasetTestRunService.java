package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

@Service
public final class PushDatasetTestRunService {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushDatasetTestRunService.class
    );
    private static final Pattern DATASET_ETAG = Pattern.compile(
        "\"push-dataset-([1-9][0-9]*)\""
    );
    private static final int MAX_SUITE_DATASETS = 20;
    private static final int MAX_EVALUATOR_VERSIONS = 128;
    private static final int MIN_INDEPENDENT_CONTROL_ITEMS = 120;
    private static final String EVALUATOR_QUALITY_WORKER_ACTOR =
        "push-evaluator-quality-comparison-worker-v1";
    private static final String GOLDEN_WORKING_EVALUATION_ACTOR =
        "push-golden-working-evaluation-worker-v1";
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetPort datasets;
    private final PushDatasetTestRunPort runs;
    private final PushEvaluatorProfilePublicationPort publications;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorPromptLineageCompiler promptLineages;
    private final PushEvaluationUploadService operationalUploads;
    private final PushEvaluationStartService operationalStarts;
    private final PushArtifactStorePort artifacts;
    private final Clock clock;
    private final ObjectMapper mapper;
    private final PushEvaluatorControlDependencyCapture controlDependencies;

    private enum ExactLaunchPurpose {
        QUALITY_EVALUATION("QUALITY_EVALUATION", false,
            "push-dataset-exact-single-evaluator-v1"),
        GOLDEN_WORKING_EVALUATION("GOLDEN_WORKING_EVALUATION", false,
            "push-dataset-golden-working-evaluation-v1"),
        INDEPENDENT_CONTROL("INDEPENDENT_CONTROL", true,
            "push-dataset-independent-control-launch-v3");

        private final String storedValue;
        private final boolean independentControl;
        private final String contractVersion;

        ExactLaunchPurpose(
            String storedValue,
            boolean independentControl,
            String contractVersion
        ) {
            this.storedValue = storedValue;
            this.independentControl = independentControl;
            this.contractVersion = contractVersion;
        }
    }

    public PushDatasetTestRunService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetPort datasets,
        PushDatasetTestRunPort runs,
        PushEvaluatorProfilePublicationPort publications,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorPromptLineageCompiler promptLineages,
        PushEvaluationUploadService operationalUploads,
        PushEvaluationStartService operationalStarts,
        PushArtifactStorePort artifacts,
        Clock clock,
        ObjectMapper mapper,
        PushEvaluatorControlDependencyCapture controlDependencies
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.controlDependencies = Objects.requireNonNull(controlDependencies, "controlDependencies");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.publications = Objects.requireNonNull(publications, "publications");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.promptLineages = Objects.requireNonNull(
            promptLineages,
            "promptLineages"
        );
        this.operationalUploads = Objects.requireNonNull(operationalUploads, "operationalUploads");
        this.operationalStarts = Objects.requireNonNull(operationalStarts, "operationalStarts");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public Mono<DatasetRevision> createRevision(
        UUID projectId, UUID datasetId, String ifMatch
    ) {
        long expected = datasetRevision(ifMatch);
        return authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> datasets.findDataset(projectId, datasetId)
                .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE)
                .filter(dataset -> dataset.purpose() != DatasetPurpose.SCREENING)
                .switchIfEmpty(Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND")))
                .filter(dataset -> dataset.revision() == expected)
                .switchIfEmpty(Mono.error(failure(
                    PRECONDITION_FAILED, "PUSH_DATASET_REVISION_CONFLICT"
                )))
                .flatMap(dataset -> datasets.listItems(projectId, datasetId)
                    .filter(item -> item.lifecycle() == ItemLifecycle.ACTIVE
                        && item.labelStatus() != LabelStatus.UNLABELED)
                    .sort(Comparator.comparing(DatasetItem::createdAt)
                        .thenComparing(DatasetItem::id))
                    .collectList()
                    .filter(items -> !items.isEmpty())
                    .switchIfEmpty(Mono.error(failure(
                        UNPROCESSABLE_ENTITY, "PUSH_DATASET_NO_LABELED_ITEMS"
                    )))
                    .flatMap(items -> runs.createRevision(new CreateRevisionCommand(
                        UUID.randomUUID(), projectId, datasetId, expected,
                        digest(items.stream().map(PushDatasetTestRunService::snapshot)
                            .toList()), actor(identity), clock.instant()
                    )).switchIfEmpty(Mono.error(failure(
                        PRECONDITION_FAILED, "PUSH_DATASET_REVISION_CONFLICT"
                    ))))));
    }

    public Mono<DatasetRevision> attestContamination(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String idempotencyKey,
        ContaminationAttestationRequest request
    ) {
        ContaminationAttestationRequest exact = validate(request);
        String exactKey = requiredHeader(idempotencyKey, "Idempotency-Key");
        String requestHash = digest(new TreeMap<>(Map.of(
            "revisionId", revisionId,
            "targetStatus", exact.targetStatus().name(),
            "reasonCode", exact.reasonCode() == null ? "" : exact.reasonCode(),
            "rationale", exact.rationale()
        )));
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                )
                .then(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE))
                .thenReturn(identity))
            .flatMap(identity -> requireRevision(projectId, datasetId, revisionId)
                .filter(revision -> revision.purpose() == DatasetPurpose.HELD_OUT)
                .switchIfEmpty(Mono.error(failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_CONTAMINATION_REQUIRES_HELD_OUT"
                )))
                .flatMap(ignored -> runs.attestContamination(
                    new ContaminationAttestationCommand(
                        UUID.randomUUID(), projectId, datasetId, revisionId,
                        exact.targetStatus(), exact.reasonCode(), exact.rationale(),
                        actor(identity), requestHash, hash(exactKey), clock.instant()
                    )
                )))
            .onErrorMap(
                IllegalStateException.class,
                error -> failure(CONFLICT, safeCode(error))
            );
    }

    public Flux<DatasetRevision> listRevisions(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .thenMany(Flux.defer(() -> runs.listRevisions(projectId, datasetId))
                .filter(PushDatasetTestRunService::externallyVisible));
    }

    public Mono<DatasetRevision> getRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireRevision(
                projectId, datasetId, revisionId
            )
                .filter(PushDatasetTestRunService::externallyVisible)
                .switchIfEmpty(Mono.error(failure(
                    NOT_FOUND, "PUSH_DATASET_REVISION_NOT_FOUND"
                )))));
    }

    public Flux<TestRun> listRuns(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .thenMany(Flux.defer(() -> runs.listRuns(projectId, datasetId))
                .filter(PushDatasetTestRunService::externallyVisible));
    }

    public Mono<TestRun> getRun(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireVisibleRun(projectId, runId)));
    }

    public Flux<TestRunItem> listRunItems(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireVisibleRun(projectId, runId)))
            .flatMapMany(run -> Flux.defer(() -> runs.listRunItems(projectId, runId))
                .map(item -> protectedOracle(run.purpose())
                    ? item.redact() : item));
    }

    public Mono<TestRun> launch(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        LaunchRunRequest request
    ) {
        return launch(projectId, datasetId, null, null, 1,
            idempotencyKey, request);
    }

    /**
     * Normal quality launch for one check. The selected evaluator is inclusive:
     * the derived publication contains one binding and the normalized binding is
     * durably written before execution.
     */
    public Mono<TestRun> launchExactSingleEvaluator(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request
    ) {
        return authorize(projectId, PUSH_QUALITY_DATASET_RUN)
            .flatMap(identity -> launchExactSingleEvaluator(
                projectId, datasetId, idempotencyKey, request, actor(identity),
                ExactLaunchPurpose.QUALITY_EVALUATION
            ));
    }

    /**
     * Freezes and starts the exact evaluator bound to a Golden working
     * dataset. The caller cannot substitute a profile or evaluator version.
     * Replaying the same command resumes the stored revision/run.
     */
    public Mono<GoldenWorkingEvaluation> launchGoldenWorkingEvaluation(
        UUID projectId,
        UUID datasetId,
        String ifMatch,
        String idempotencyKey
    ) {
        long expectedDatasetRevision = datasetRevision(ifMatch);
        requiredHeader(idempotencyKey, "Idempotency-Key");
        return authorize(projectId, PUSH_QUALITY_GOLDEN_CURATE)
            .flatMap(identity -> runs.findGoldenWorkingTarget(
                    projectId, datasetId
                )
                .switchIfEmpty(Mono.error(failure(
                    NOT_FOUND, "PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND"
                )))
                .flatMap(target -> freezeGoldenWorkingRevision(
                    projectId, datasetId, expectedDatasetRevision,
                    actor(identity)
                )
                    .flatMap(revision -> launchExactSingleEvaluator(
                        projectId, datasetId,
                        "golden-working-evaluation:" + revision.id(),
                        new ExactSingleEvaluatorLaunchRequest(
                            revision.id(),
                            target.profilePublicationId(),
                            new EvaluatorVersionSelection(
                                target.evaluatorCode(),
                                target.evaluatorVersionId()
                            )
                        ),
                        GOLDEN_WORKING_EVALUATION_ACTOR,
                        ExactLaunchPurpose.GOLDEN_WORKING_EVALUATION
                    )
                        .map(run -> new GoldenWorkingEvaluation(
                            target.programId(), target.evaluatorCode(),
                            target.evaluatorVersionId(),
                            target.profilePublicationId(), revision, run
                        )))));
    }

    /**
     * Public independent-control boundary. Control evidence may only refer to
     * a sufficiently large immutable CLEAN HELD_OUT revision.
     */
    public Mono<TestRun> launchIndependentControlExactSingleEvaluator(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request
    ) {
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_APPROVE)
            .flatMap(identity -> launchExactSingleEvaluator(
                projectId, datasetId, idempotencyKey, request, actor(identity),
                ExactLaunchPurpose.INDEPENDENT_CONTROL
            ));
    }

    /**
     * Internal worker-only boundary. No HTTP controller exposes this method;
     * the fixed actor keeps dataset-run idempotency stable across restarts.
     */
    public Mono<TestRun> launchExactSingleEvaluatorForQualityWorker(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request
    ) {
        return launchExactSingleEvaluator(
            projectId, datasetId, idempotencyKey, request,
            EVALUATOR_QUALITY_WORKER_ACTOR,
            ExactLaunchPurpose.QUALITY_EVALUATION
        );
    }

    private Mono<TestRun> launchExactSingleEvaluator(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request,
        String runActor,
        ExactLaunchPurpose launchPurpose
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(launchPurpose, "launchPurpose");
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        String actor = Objects.requireNonNull(runActor, "runActor");
        boolean requireIndependentControlRevision =
            launchPurpose.independentControl;
        LaunchRunRequest planRequest = new LaunchRunRequest(
            request.datasetRevisionId(),
            request.profilePublicationId(),
            List.of(request.evaluatorVersion())
        );
        Mono<DatasetRevision> revision = requireRevision(
            projectId, datasetId, request.datasetRevisionId()
        );
        Mono<TestRun> create = revision.flatMap(exactRevision -> {
            Mono<DatasetRevision> admittedRevision = requireIndependentControlRevision
                ? requireIndependentControlRevision(exactRevision)
                    .flatMap(value -> resolvePublishedBinding(
                            projectId, request.profilePublicationId(),
                            request.evaluatorVersion()
                        )
                        .flatMap(binding -> runs.hasIndependentControlIsolation(
                            projectId, datasetId, value.id(),
                            value.contentSha256(), request.profilePublicationId(),
                            binding.evaluatorCode(), binding.evaluatorVersionId(),
                            binding.evaluatorVersion(), bindingSha256(binding)
                        ))
                        .filter(Boolean.TRUE::equals)
                        .switchIfEmpty(Mono.error(failure(
                            UNPROCESSABLE_ENTITY,
                            "PUSH_DATASET_INDEPENDENT_CONTROL_ISOLATION_REQUIRED"
                        )))
                        .thenReturn(value))
                : Mono.just(exactRevision);
            return admittedRevision.flatMap(admittedExactRevision ->
                resolveExactPublication(projectId, request, actor)
                    .flatMap(publication -> {
                        EvaluatorBinding exact = publication.publication().bindings()
                            .getFirst();
                        String fingerprint = digest(Map.of(
                            "contractVersion", launchPurpose.contractVersion,
                            "datasetRevisionId", admittedExactRevision.id(),
                            "publication", publication.publication(),
                            "evaluatorVersionId", exact.evaluatorVersionId()
                        ));
                        Map<String, Object> plan = new LinkedHashMap<>(runPlan(
                            publication, planRequest, RunTarget.EVALUATOR_VERSION
                        ));
                        // Server-owned origin, persisted only after the independent admission checks above.
                        // A different request fingerprint prevents an ordinary run being reused as control.
                        plan.put("launchProvenanceVersion", "push-dataset-exact-launch-provenance-v1");
                        plan.put("launchPurpose", launchPurpose.storedValue);
                        Mono<Map<String, Object>> admittedPlan = requireIndependentControlRevision
                            ? controlDependencies.capture(projectId, exact).map(snapshot -> {
                            plan.put("admissionDependencies", snapshot);
                            plan.put("admissionDependenciesVersion", PushEvaluatorControlAdmissionSnapshot.VERSION);
                            return Map.copyOf(plan);
                        }).switchIfEmpty(Mono.error(new IllegalStateException("CONTROL_DEPENDENCIES_UNAVAILABLE")))
                            : Mono.just(Map.copyOf(plan));
                        return admittedPlan.flatMap(frozenPlan -> runs.createRun(new CreateRunCommand(
                                UUID.randomUUID(), projectId, datasetId,
                                admittedExactRevision.id(),
                                null, null, publication.id(),
                                publication.publication().profileId(),
                                publication.publication().profileVersion(),
                                publication.publication().executionPlanDigest(),
                                frozenPlan, requireIndependentControlRevision
                                ? digest(Map.of("requestFingerprint", fingerprint,
                                "admissionDependencies", frozenPlan.get("admissionDependencies")))
                                : fingerprint, hash(key), 1,
                                actor, clock.instant()
                            )))
                            .flatMap(run -> persistExactBinding(run, exact)
                                .then(run.status() == RunStatus.PREPARING
                                    && run.operationalRunId() == null
                                    ? provisionOperationalRun(run, publication, key)
                                    : Mono.just(run)));
                    })
            );
        })
            .onErrorMap(IllegalArgumentException.class,
                error -> failure(BAD_REQUEST, safeCode(error)));
        return Mono.defer(() -> {
            Mono<TestRun> lookup = runs.findRunByKey(projectId, actor, hash(key));
            return lookup == null ? Mono.<TestRun>empty() : lookup;
        }).flatMap(existing -> runs.loadRunPlan(projectId, existing.id()).flatMap(plan -> {
            String purpose = launchPurpose.storedValue;
            if (!existing.datasetId().equals(datasetId) || !existing.datasetRevisionId().equals(request.datasetRevisionId())
                || !purpose.equals(plan.get("launchPurpose"))
                || !Objects.equals(mapper.convertValue(plan.get("request"), LaunchRunRequest.class), planRequest)
                || (existing.status() == RunStatus.PREPARING
                && !"push-dataset-provisioning-v1".equals(plan.get("provisioningVersion")))) {
                return Mono.error(failure(CONFLICT, "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"));
            }
            return existing.status() == RunStatus.PREPARING ? recoverProvisioning(existing) : Mono.just(existing);
        })).switchIfEmpty(Mono.defer(() -> create));
    }

    private Mono<DatasetRevision> freezeGoldenWorkingRevision(
        UUID projectId,
        UUID datasetId,
        long expectedDatasetRevision,
        String actor
    ) {
        return datasets.findDataset(projectId, datasetId)
            .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE
                && dataset.purpose() == DatasetPurpose.CALIBRATION)
            .switchIfEmpty(Mono.error(failure(
                NOT_FOUND, "PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND"
            )))
            .filter(dataset -> dataset.revision() == expectedDatasetRevision)
            .switchIfEmpty(Mono.error(failure(
                PRECONDITION_FAILED, "PUSH_DATASET_REVISION_CONFLICT"
            )))
            .flatMap(dataset -> datasets.listItems(projectId, datasetId)
                .filter(item -> item.lifecycle() == ItemLifecycle.ACTIVE
                    && item.labelStatus() != LabelStatus.UNLABELED)
                .sort(Comparator.comparing(DatasetItem::createdAt)
                    .thenComparing(DatasetItem::id))
                .collectList()
                .filter(items -> !items.isEmpty())
                .switchIfEmpty(Mono.error(failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_NO_LABELED_ITEMS"
                )))
                .flatMap(items -> runs.createRevision(
                    new CreateRevisionCommand(
                        UUID.randomUUID(), projectId, datasetId,
                        expectedDatasetRevision,
                        digest(items.stream()
                            .map(PushDatasetTestRunService::snapshot)
                            .toList()),
                        actor, clock.instant()
                    )
                ).switchIfEmpty(Mono.error(failure(
                    PRECONDITION_FAILED,
                    "PUSH_DATASET_REVISION_CONFLICT"
                )))));
    }

    private static Mono<DatasetRevision> requireIndependentControlRevision(
        DatasetRevision revision
    ) {
        if (revision.purpose() == DatasetPurpose.HELD_OUT
            && revision.contaminationStatus() == ContaminationStatus.CLEAN
            && revision.itemCount() >= MIN_INDEPENDENT_CONTROL_ITEMS) {
            return Mono.just(revision);
        }
        return Mono.error(failure(
            UNPROCESSABLE_ENTITY,
            "PUSH_DATASET_INDEPENDENT_CONTROL_REVISION_NOT_READY"
        ));
    }

    private Mono<TestRun> launch(
        UUID projectId,
        UUID datasetId,
        UUID suiteId,
        UUID parentRunId,
        int attempt,
        String idempotencyKey,
        LaunchRunRequest request
    ) {
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        LaunchRunRequest valid = validate(request);
        return authorize(projectId, PUSH_QUALITY_DATASET_RUN)
            .flatMap(identity -> {
                String runActor = actor(identity);
                return Mono.zip(
                    requireRevision(projectId, datasetId, valid.datasetRevisionId())
                        .filter(PushDatasetTestRunService::externallyVisible)
                        .switchIfEmpty(Mono.error(failure(
                            NOT_FOUND, "PUSH_DATASET_REVISION_NOT_FOUND"
                        ))),
                    resolvePublication(projectId, valid, runActor)
                ).flatMap(parts -> {
                    DatasetRevision revision = parts.getT1();
                    StoredPublication publication = parts.getT2();
                    String fingerprint = digest(Map.of(
                        "datasetRevisionId", revision.id(),
                        "publication", publication.publication()
                    ));
                    Map<String, Object> plan = runPlan(
                        publication, valid, RunTarget.PROFILE
                    );
                    return runs.createRun(new CreateRunCommand(
                            UUID.randomUUID(), projectId, datasetId, revision.id(),
                            suiteId, parentRunId, publication.id(),
                            publication.publication().profileId(),
                            publication.publication().profileVersion(),
                            publication.publication().executionPlanDigest(),
                            plan, fingerprint, hash(key), attempt,
                            runActor, clock.instant()
                        ))
                        .flatMap(run -> run.status() == RunStatus.PREPARING
                            && run.operationalRunId() == null
                            ? provisionOperationalRun(run, publication, key)
                            : Mono.just(run));
                });
            })
            .onErrorMap(IllegalArgumentException.class,
                error -> failure(BAD_REQUEST, safeCode(error)));
    }

    public Mono<TestRun> retry(
        UUID projectId, UUID runId, String idempotencyKey
    ) {
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        return authorize(projectId, PUSH_QUALITY_DATASET_RUN)
            .flatMap(identity -> requireVisibleRun(projectId, runId)
                .filter(run -> run.status() == RunStatus.FAILED
                    || run.status() == RunStatus.PARTIAL)
                .switchIfEmpty(Mono.error(failure(CONFLICT,
                    "PUSH_DATASET_TEST_RUN_NOT_RETRYABLE")))
                .flatMap(previous -> runs.loadRunPlan(projectId, runId).flatMap(plan -> {
                    StoredPublication publication = frozenPublication(previous, plan);
                    String runActor = actor(identity);
                    Mono<Void> permission = "INDEPENDENT_CONTROL".equals(plan.get("launchPurpose"))
                        ? permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE) : Mono.empty();
                    Mono<TestRun> create = Mono.defer(() ->
                        requireRevision(projectId, previous.datasetId(), previous.datasetRevisionId())
                            .filter(PushDatasetTestRunService::externallyVisible)
                            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "PUSH_DATASET_REVISION_NOT_FOUND")))
                            .then(assertFrozenControlAdmission(previous, publication, true))
                            .then(runs.createRun(new CreateRunCommand(
                                UUID.randomUUID(), projectId, previous.datasetId(), previous.datasetRevisionId(),
                                previous.suiteId(), previous.id(), publication.id(), previous.profileId(),
                                previous.profileVersion(), previous.executionPlanDigest(), plan,
                                digest(frozenPlanJson(Map.of("retryVersion", "push-dataset-frozen-retry-v1",
                                    "parentRunId", previous.id(), "runPlan", plan))),
                                hash(key), Math.addExact(previous.attempt(), 1), runActor, clock.instant()
                            )))
                            .flatMap(child -> resumeFrozenRetry(previous, child, plan)));
                    return permission.then(Mono.defer(() -> runs.findRunByKey(projectId, runActor, hash(key))))
                        .flatMap(existing -> resumeFrozenRetry(previous, existing, plan))
                        .switchIfEmpty(create);
                })));
    }

    private Mono<TestRun> resumeFrozenRetry(TestRun previous, TestRun child, Map<String, Object> originalPlan) {
        if (!previous.id().equals(child.parentRunId())
            || !previous.datasetId().equals(child.datasetId())
            || !previous.datasetRevisionId().equals(child.datasetRevisionId())
            || !Objects.equals(previous.suiteId(), child.suiteId())
            || child.attempt() != Math.addExact(previous.attempt(), 1)) {
            return Mono.error(failure(CONFLICT, "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"));
        }
        return runs.loadRunPlan(child.projectId(), child.id()).flatMap(plan -> {
            if (!frozenPlanJson(originalPlan).equals(frozenPlanJson(plan))) {
                return Mono.error(failure(CONFLICT, "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"));
            }
            StoredPublication publication = frozenPublication(child, plan);
            Mono<Void> binding = plan.containsKey("launchPurpose")
                ? persistExactBinding(child, publication.publication().bindings().getFirst()) : Mono.empty();
            return binding.then(child.status() == RunStatus.PREPARING
                ? provisionOperationalRun(child, publication, "") : Mono.just(child));
        });
    }

    private StoredPublication frozenPublication(TestRun run, Map<String, Object> plan) {
        if (!"push-dataset-test-run-plan-v1".equals(plan.get("schemaVersion"))
            || !"push-dataset-provisioning-v1".equals(plan.get("provisioningVersion"))) {
            throw failure(CONFLICT, "PUSH_DATASET_FROZEN_PLAN_UNAVAILABLE");
        }
        StoredPublication publication;
        Publication embeddedPublication;
        LaunchRunRequest request;
        try {
            publication = mapper.convertValue(plan.get("storedPublication"), StoredPublication.class);
            embeddedPublication = mapper.convertValue(plan.get("publication"), Publication.class);
            request = mapper.convertValue(plan.get("request"), LaunchRunRequest.class);
        } catch (IllegalArgumentException error) {
            throw failure(CONFLICT, "PUSH_DATASET_FROZEN_PLAN_INVALID");
        }
        if (publication == null || request == null || publication.publication() == null
            || !publication.id().equals(run.profilePublicationId())
            || !publication.publication().projectId().equals(run.projectId())
            || !publication.publication().profileId().equals(run.profileId())
            || publication.publication().profileVersion() != run.profileVersion()
            || !run.datasetRevisionId().equals(request.datasetRevisionId())
            || !run.executionPlanDigest().equals(publication.publication().executionPlanDigest())
            || !run.executionPlanDigest().equals(plan.get("executionPlanDigest"))
            || !publication.id().toString().equals(String.valueOf(plan.get("publicationId")))
            || !publication.publication().equals(embeddedPublication)) {
            throw failure(CONFLICT, "PUSH_DATASET_PROVISIONING_PUBLICATION_DRIFT");
        }
        if (plan.containsKey("launchPurpose")) {
            var bindings = publication.publication().bindings();
            if (!"push-dataset-exact-launch-provenance-v1".equals(plan.get("launchProvenanceVersion"))
                || !("QUALITY_EVALUATION".equals(plan.get("launchPurpose"))
                || "GOLDEN_WORKING_EVALUATION".equals(plan.get("launchPurpose"))
                || "INDEPENDENT_CONTROL".equals(plan.get("launchPurpose")))
                || bindings.size() != 1 || request.evaluatorVersionOverrides().size() != 1
                || !bindings.getFirst().evaluatorCode().equals(request.evaluatorVersionOverrides().getFirst().evaluatorCode())
                || !bindings.getFirst().evaluatorVersionId().equals(request.evaluatorVersionOverrides().getFirst().evaluatorVersionId())) {
                throw failure(CONFLICT, "PUSH_DATASET_EXACT_BINDING_DRIFT");
            }
        }
        return publication;
    }

    private com.fasterxml.jackson.databind.JsonNode frozenPlanJson(Object value) {
        return orderFrozenPlanJson(mapper.valueToTree(value));
    }

    private com.fasterxml.jackson.databind.JsonNode orderFrozenPlanJson(com.fasterxml.jackson.databind.JsonNode node) {
        if (node.isObject()) {
            var fields = new java.util.TreeMap<String, com.fasterxml.jackson.databind.JsonNode>();
            node.fields().forEachRemaining(entry -> fields.put(entry.getKey(), orderFrozenPlanJson(entry.getValue())));
            var ordered = mapper.createObjectNode();
            fields.forEach(ordered::set);
            return ordered;
        }
        if (node.isArray()) {
            var ordered = mapper.createArrayNode();
            node.forEach(child -> ordered.add(orderFrozenPlanJson(child)));
            return ordered;
        }
        // JSONB round trips may change numeric Java types, not their value.
        // Do not normalize strings: frozen prompt/configuration text stays exact.
        if (node.isNumber()) return com.fasterxml.jackson.databind.node.DecimalNode
            .valueOf(node.decimalValue().stripTrailingZeros());
        return node;
    }

    public Mono<TestSuite> launchSuite(
        UUID projectId, String idempotencyKey, LaunchSuiteRequest request
    ) {
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        LaunchSuiteRequest valid = validate(request);
        return authorize(projectId, PUSH_QUALITY_DATASET_RUN)
            .flatMap(identity -> Flux.fromIterable(valid.datasets())
                .concatMap(selection -> requireRevision(
                    projectId, selection.datasetId(),
                    selection.datasetRevisionId()
                ))
                .then(resolvePublication(projectId, new LaunchRunRequest(
                    valid.datasets().getFirst().datasetRevisionId(),
                    valid.profilePublicationId(), valid.evaluatorVersionOverrides()
                ), actor(identity)))
                .then(runs.createSuite(new CreateSuiteCommand(
                    UUID.randomUUID(), projectId, valid.name().trim(),
                    digest(valid), hash(key), actor(identity), clock.instant()
                ))))
            .flatMap(suite -> Flux.fromIterable(valid.datasets())
                .concatMap(selection -> launch(
                    projectId, selection.datasetId(), suite.id(), null, 1,
                    key + ":" + selection.datasetRevisionId(),
                    new LaunchRunRequest(
                        selection.datasetRevisionId(),
                        valid.profilePublicationId(),
                        valid.evaluatorVersionOverrides()
                    )
                ))
                .then(runs.refreshSuite(projectId, suite.id(), clock.instant())));
    }

    public Mono<TestSuite> getSuite(UUID projectId, UUID suiteId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> runs.findSuite(projectId, suiteId)))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_TEST_SUITE_NOT_FOUND")));
    }

    private Mono<TestRun> provisionOperationalRun(
        TestRun run, StoredPublication publication, String idempotencyKey
    ) {
        return runs.loadRevisionItems(run.datasetRevisionId()).collectList()
            .filter(items -> !items.isEmpty())
            .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_REVISION_EMPTY")))
            .flatMap(items -> csv(run, items))
            .flatMap(bytes -> runs.reserveProvisioning(run.projectId(), run.id(), hashBytes(bytes))
                .flatMap(ignored -> provisionNextPhase(run, publication, bytes)))
            .doOnError(error -> logProvisionFailure(run, error));
    }

    /**
     * Worker-only recovery of an already-authorized immutable launch plan.
     */
    public Mono<TestRun> recoverProvisioning(TestRun run) {
        return runs.loadRunPlan(run.projectId(), run.id()).flatMap(plan -> {
            StoredPublication publication = frozenPublication(run, plan);
            Mono<Void> binding = plan.containsKey("launchPurpose")
                ? persistExactBinding(run, publication.publication().bindings().getFirst()) : Mono.empty();
            return binding.then(provisionOperationalRun(run, publication, ""));
        });
    }

    private Mono<TestRun> provisionNextPhase(TestRun original, StoredPublication publication, byte[] bytes) {
        return runs.withProvisioningFence(original.projectId(), original.id(), owner -> {
            if ("ATTACHED".equals(owner.phase())) return Mono.just(owner);
            return runs.findRun(original.projectId(), original.id()).flatMap(current -> {
                if (current.status() != RunStatus.PREPARING) {
                    return Mono.error(failure(CONFLICT, "PUSH_DATASET_PROVISIONING_RUN_NOT_PREPARING"));
                }
                return switch (owner.phase()) {
                    case "RESERVED" -> operationalUploads.uploadExactForTrustedWorker(current.projectId(),
                            owner.operationalRunId(), bytes, EVALUATOR_QUALITY_WORKER_ACTOR)
                        .flatMap(draft -> runs.bindOperationalDraft(current.projectId(), current.id(), current.revision(), draft.id()))
                        .then(runs.advanceProvisioning(owner, "DRAFT_READY", null));
                    case "DRAFT_READY" -> assertFrozenControlAdmission(current, publication, true)
                        .then(prepareOperationalStart(current, owner, publication))
                        .flatMap(start -> runs.advanceProvisioning(owner, "START_READY", start));
                    case "START_READY" -> assertFrozenControlAdmission(current, publication, false)
                        .then(operationalStarts.commitPreparedStartForTrustedWorker(owner.start(), EVALUATOR_QUALITY_WORKER_ACTOR))
                        .flatMap(started -> runs.attachOperationalRun(current.projectId(), current.id(), current.revision(), started.id(), clock.instant()))
                        .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_OPERATIONAL_ATTACH_CONFLICT")))
                        .then(runs.advanceProvisioning(owner, "ATTACHED", null));
                    default -> Mono.error(failure(CONFLICT, "PUSH_DATASET_PROVISIONING_PHASE_INVALID"));
                };
            });
        }).flatMap(state -> "ATTACHED".equals(state.phase())
            ? runs.findRun(original.projectId(), original.id())
            : provisionNextPhase(original, publication, bytes));
    }

    private static String hashBytes(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Mono<com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit> prepareOperationalStart(
        TestRun current, Provisioning owner, StoredPublication publication) {
        return runs.loadRunPlan(current.projectId(), current.id()).flatMap(plan ->
            operationalStarts.readForTrustedWorker(current.projectId(), owner.operationalRunId(), EVALUATOR_QUALITY_WORKER_ACTOR)
                .flatMap(draft -> {
                    var request = new StartRequest(publication.publication().profileId(), "dataset-test-run:" + current.id());
                    return "INDEPENDENT_CONTROL".equals(plan.get("launchPurpose"))
                        ? operationalStarts.prepareIndependentControlStartForTrustedWorker(current.projectId(), draft.id(), draft.etag(), owner.startKey(),
                        request, publication, mapper.convertValue(plan.get("admissionDependencies"), PushEvaluatorTestDependencies.class), EVALUATOR_QUALITY_WORKER_ACTOR)
                        : operationalStarts.prepareStartForTrustedWorker(current.projectId(), draft.id(), draft.etag(), owner.startKey(), request, publication, EVALUATOR_QUALITY_WORKER_ACTOR);
                }));
    }

    private Mono<Void> assertFrozenControlAdmission(TestRun run, StoredPublication publication, boolean preparingStart) {
        return runs.loadRunPlan(run.projectId(), run.id()).flatMap(plan -> {
            if (!"INDEPENDENT_CONTROL".equals(plan.get("launchPurpose"))) return Mono.empty();
            LaunchRunRequest request = mapper.convertValue(plan.get("request"), LaunchRunRequest.class);
            EvaluatorBinding binding = publication.publication().bindings().getFirst();
            Mono<Void> admitted = requireRevision(run.projectId(), run.datasetId(), run.datasetRevisionId())
                .flatMap(PushDatasetTestRunService::requireIndependentControlRevision)
                .flatMap(revision -> runs.hasIndependentControlIsolation(run.projectId(), run.datasetId(), revision.id(),
                    revision.contentSha256(), request.profilePublicationId(),
                    binding.evaluatorCode(), binding.evaluatorVersionId(),
                    binding.evaluatorVersion(), bindingSha256(binding)))
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_INDEPENDENT_CONTROL_ISOLATION_REQUIRED"))).then();
            if (!preparingStart) return admitted;
            PushEvaluatorTestDependencies frozen = mapper.convertValue(plan.get("admissionDependencies"), PushEvaluatorTestDependencies.class);
            return admitted.then(controlDependencies.verifyFrozen(run.projectId(), binding, frozen));
        });
    }

    private static boolean protectedOracle(DatasetPurpose purpose) {
        return purpose == DatasetPurpose.HELD_OUT
            || purpose == DatasetPurpose.PRODUCTION_MONITORING
            || purpose == DatasetPurpose.SCREENING;
    }

    private Mono<StoredPublication> resolvePublication(
        UUID projectId, LaunchRunRequest request, String actor
    ) {
        return publications.findById(projectId, request.profilePublicationId())
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_PROFILE_PUBLICATION_NOT_FOUND")))
            .flatMap(base -> request.evaluatorVersionOverrides().isEmpty()
                ? Mono.just(base)
                : profileWithVersionOverrides(
                base, request.evaluatorVersionOverrides(), actor
                ));
    }

    private Mono<EvaluatorBinding> resolvePublishedBinding(
        UUID projectId,
        UUID profilePublicationId,
        EvaluatorVersionSelection selection
    ) {
        return publications.findById(projectId, profilePublicationId)
            .switchIfEmpty(Mono.error(failure(
                NOT_FOUND, "PUSH_DATASET_PROFILE_PUBLICATION_NOT_FOUND"
            )))
            .flatMap(publication -> {
                List<EvaluatorBinding> matches = publication.publication()
                    .bindings().stream()
                    .filter(binding -> binding.evaluatorCode().equals(
                        selection.evaluatorCode()
                    ))
                    .filter(binding -> binding.evaluatorVersionId().equals(
                        selection.evaluatorVersionId()
                    ))
                    .toList();
                if (matches.size() != 1) {
                    return Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_INDEPENDENT_CONTROL_BINDING_REQUIRED"
                    ));
                }
                return Mono.just(matches.getFirst());
            });
    }

    private Mono<StoredPublication> resolveExactPublication(
        UUID projectId,
        ExactSingleEvaluatorLaunchRequest request,
        String actor
    ) {
        EvaluatorVersionSelection selection = request.evaluatorVersion();
        return publications.findById(projectId, request.profilePublicationId())
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_PROFILE_PUBLICATION_NOT_FOUND")))
            .flatMap(base -> {
                List<EvaluatorBinding> codeMatches = base.publication()
                    .bindings().stream()
                    .filter(binding -> binding.evaluatorCode().equals(
                        selection.evaluatorCode()
                    ))
                    .toList();
                if (codeMatches.isEmpty()) {
                    return Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_NOT_IN_PROFILE"
                    ));
                }
                List<EvaluatorBinding> exactMatches = codeMatches.stream()
                    .filter(binding -> binding.evaluatorVersionId().equals(
                        selection.evaluatorVersionId()
                    ))
                    .toList();
                if (exactMatches.size() == 1) {
                    return deriveExactPublication(
                        base, exactMatches.getFirst(), actor
                    );
                }
                if (exactMatches.size() > 1 || codeMatches.size() != 1) {
                    return Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_BINDING_AMBIGUOUS"
                    ));
                }
                EvaluatorBinding existing = codeMatches.getFirst();
                return evaluators.findVersion(
                        selection.evaluatorCode(),
                        selection.evaluatorVersionId()
                    )
                    .filter(version -> version.definition().lifecycleState()
                        == LifecycleState.ACTIVE)
                    .switchIfEmpty(Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_VERSION_UNAVAILABLE"
                    )))
                    .map(version -> binding(version, existing))
                    .flatMap(exact -> deriveExactPublication(
                        base, exact, actor
                    ));
            });
    }

    private Mono<StoredPublication> deriveExactPublication(
        StoredPublication base,
        EvaluatorBinding binding,
        String actor
    ) {
        List<EvaluatorBinding> bindings = List.of(binding);
        return promptLineages.capture(
                base.publication().projectId(), bindings
            )
            .switchIfEmpty(Mono.error(failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_EVALUATOR_PROMPT_LINEAGE_UNAVAILABLE"
            )))
            .flatMap(lineage -> {
                RuntimeConfiguration runtime = runtimeForScopedBindings(
                    base.publication().runtimeConfiguration(),
                    bindings,
                    lineage
                );
                PushEvaluatorExecutionPlan plan =
                    PushEvaluatorExecutionPlan.compileBindings(bindings);
                String publicationDigest = digest(Map.of(
                    "derivationVersion",
                    "push-dataset-exact-single-evaluator-publication-v1",
                    "executionPlanDigest", plan.digest(),
                    "runtimeConfiguration", runtime,
                    "evaluatorVersionId", binding.evaluatorVersionId()
                ));
                Publication publication = new Publication(
                    base.publication().publicationVersion(),
                    base.publication().projectId(),
                    base.publication().profileId(),
                    derivedProfileVersion(publicationDigest),
                    bindings,
                    plan.digest(),
                    base.publication().publishedAt(),
                    runtime
                );
                return publications.append(publication, actor);
            });
    }

    private Mono<Void> persistExactBinding(
        TestRun run,
        EvaluatorBinding binding
    ) {
        String outputDigest = digest(binding.executionConfiguration().output());
        String bindingFingerprint = digest(Map.of(
            "contractVersion", "push-dataset-exact-binding-v1",
            "runId", run.id(),
            "datasetRevisionId", run.datasetRevisionId(),
            "evaluatorCode", binding.evaluatorCode(),
            "evaluatorVersionId", binding.evaluatorVersionId(),
            "artifactDigest", binding.definitionDigest(),
            "outputSchemaDigest", outputDigest
        ));
        return runs.createExactBinding(new ExactEvaluatorBinding(
            run.id(), run.projectId(), run.datasetId(),
            run.datasetRevisionId(), binding.evaluatorCode(),
            binding.evaluatorVersionId(), binding.evaluatorVersion(),
            binding.definitionDigest(), outputDigest, bindingFingerprint,
            clock.instant()
        ));
    }

    /**
     * Applies version overrides inside the selected profile. This is still a
     * PROFILE target: it never means that the caller selected one evaluator.
     */
    private Mono<StoredPublication> profileWithVersionOverrides(
        StoredPublication base,
        List<EvaluatorVersionSelection> selections,
        String actor
    ) {
        Map<String, EvaluatorBinding> baseBindings = base.publication().bindings()
            .stream().collect(Collectors.toMap(
                EvaluatorBinding::evaluatorCode, Function.identity()
            ));
        Map<String, EvaluatorVersionSelection> selectedByCode = selections.stream()
            .collect(Collectors.toMap(
                EvaluatorVersionSelection::evaluatorCode,
                Function.identity()
            ));
        if (selectedByCode.keySet().stream().anyMatch(code -> !baseBindings.containsKey(code))) {
            return Mono.error(failure(UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_EVALUATOR_NOT_IN_PROFILE"));
        }
        List<EvaluatorVersionSelection> overrides = selections.stream()
            .filter(selection -> !selection.evaluatorVersionId().equals(
                baseBindings.get(selection.evaluatorCode()).evaluatorVersionId()
            ))
            .toList();
        if (overrides.isEmpty()) {
            return Mono.just(base);
        }
        return Flux.fromIterable(overrides)
            .concatMap(selection -> {
                EvaluatorBinding existing = baseBindings.get(
                    selection.evaluatorCode()
                );
                return evaluators.findVersion(
                        selection.evaluatorCode(), selection.evaluatorVersionId()
                    )
                    .filter(version -> version.definition().lifecycleState()
                        == LifecycleState.ACTIVE)
                    .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_VERSION_UNAVAILABLE")))
                    .map(version -> binding(version, existing));
            })
            .sort(Comparator.comparing(EvaluatorBinding::evaluatorCode))
            .collectList()
            .flatMap(bindings -> {
                return promptLineages.capture(
                        base.publication().projectId(),
                        bindings
                    )
                    .switchIfEmpty(Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_PROMPT_LINEAGE_UNAVAILABLE"
                    )))
                    .flatMap(lineage -> {
                        RuntimeConfiguration runtime = runtimeForScopedBindings(
                            base.publication().runtimeConfiguration(),
                            bindings,
                            lineage
                        );
                        PushEvaluatorExecutionPlan plan =
                            PushEvaluatorExecutionPlan.compileBindings(bindings);
                        String publicationDigest = digest(Map.of(
                            "derivationVersion",
                            "push-dataset-profile-version-overrides-publication-v1",
                            "executionPlanDigest", plan.digest(),
                            "runtimeConfiguration", runtime
                        ));
                        Publication publication = new Publication(
                            base.publication().publicationVersion(),
                            base.publication().projectId(),
                            base.publication().profileId(),
                            derivedProfileVersion(publicationDigest),
                            bindings, plan.digest(),
                            base.publication().publishedAt(), runtime
                        );
                        return publications.append(publication, actor);
                    });
            });
    }

    private RuntimeConfiguration runtimeForScopedBindings(
        RuntimeConfiguration base,
        List<EvaluatorBinding> bindings,
        EvaluatorPromptLineage lineage
    ) {
        RuntimeConfiguration required = Objects.requireNonNull(
            base,
            "runtimeConfiguration"
        );
        ProfileScorePolicy basePolicy = Objects.requireNonNull(
            required.scorePolicy(),
            "scorePolicy"
        );
        ScoreFormulaSnapshot scopedFormula = formulaForScopedBindings(
            basePolicy.scoreFormula(),
            bindings
        );
        Map<String, Integer> scopedWeights = scopedFormula == null
            ? bindings.stream().collect(Collectors.toMap(
            EvaluatorBinding::evaluatorCode,
            ignored -> 1,
            (left, right) -> left,
            LinkedHashMap::new
        ))
            : scopedFormula.definition().evaluatorWeights().stream()
            .collect(Collectors.toMap(
                EvaluatorWeight::evaluatorCode,
                ignored -> 1,
                (left, right) -> left,
                LinkedHashMap::new
            ));
        ProfileScorePolicy scopedPolicy = new ProfileScorePolicy(
            scopedWeights,
            basePolicy.rowThreshold(),
            basePolicy.batchThreshold(),
            basePolicy.reaction(),
            scopedFormula,
            exactDecisionPolicy(basePolicy.decisionPolicy(), scopedFormula, bindings)
        );
        return new RuntimeConfiguration(
            required.snapshotVersion(),
            required.profileFamilyId(),
            required.profileSchemaVersion(),
            required.profileConfigFingerprint(),
            required.requestedAiMode(),
            scopedPolicy,
            Objects.requireNonNull(lineage, "evaluatorPromptLineage")
        );
    }

    private ScoreFormulaSnapshot formulaForScopedBindings(
        ScoreFormulaSnapshot base,
        List<EvaluatorBinding> bindings
    ) {
        if (base == null) {
            return null;
        }
        Map<String, UUID> exactVersions = bindings.stream().collect(
            Collectors.toUnmodifiableMap(
                EvaluatorBinding::evaluatorCode,
                EvaluatorBinding::evaluatorVersionId
            )
        );
        ScoreFormulaDefinition definition = base.definition();
        List<EvaluatorWeight> exactFormulaBindings = definition
            .evaluatorWeights().stream()
            .filter(weight -> exactVersions.containsKey(weight.evaluatorCode()))
            .map(weight -> new EvaluatorWeight(
                weight.evaluatorCode(),
                exactVersions.get(weight.evaluatorCode()),
                weight.groupId(),
                weight.weight(),
                weight.aggregation(),
                weight.participatesInCalculation(),
                weight.enabled()
            ))
            .toList();
        List<ScoreGroup> exactGroups;
        if (exactFormulaBindings.isEmpty()) {
            // A standalone test of an advisory evaluator still needs its own
            // score, not the absent scores of the parent profile's evaluators.
            // Split only to respect the integer percentage contract (max 100
            // positively weighted evaluators per group).
            var selected = bindings.stream().sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode)).toList();
            var groups = new ArrayList<ScoreGroup>();
            var weights = new ArrayList<EvaluatorWeight>();
            var sizes = new LinkedHashMap<String, Integer>();
            for (int from = 0; from < selected.size(); from += 100) {
                String group = "DATASET_SELECTION_" + (from / 100 + 1);
                var chunk = selected.subList(from, Math.min(from + 100, selected.size()));
                sizes.put(group, chunk.size());
                var percentages = normalizePercentWeights(chunk.stream().collect(Collectors.toMap(EvaluatorBinding::evaluatorCode, ignored -> 1)));
                chunk.forEach(binding -> weights.add(new EvaluatorWeight(binding.evaluatorCode(), binding.evaluatorVersionId(), group, percentages.get(binding.evaluatorCode()), EvaluatorAggregation.AVERAGE, true,
                    definition.schemaVersion().equals(PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION) ? true : null)));
            }
            var groupPercentages = normalizePercentWeights(sizes);
            int order = 0;
            for (String group : sizes.keySet())
                groups.add(new ScoreGroup(group, "Выбранные проверки", groupPercentages.get(group), order++, GroupAggregation.AVERAGE, true,
                    definition.schemaVersion().equals(PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION) ? true : null));
            exactGroups = List.copyOf(groups);
            exactFormulaBindings = List.copyOf(weights);
        } else {
            Set<String> groupIds = exactFormulaBindings.stream().map(EvaluatorWeight::groupId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<String, Integer> topLevelWeights = new LinkedHashMap<>();
            definition.groups().stream().filter(group -> groupIds.contains(group.groupId()))
                .forEach(group -> topLevelWeights.put("GROUP:" + group.groupId(), group.weight()));
            exactFormulaBindings.stream().filter(weight -> weight.groupId() == null)
                .forEach(weight -> topLevelWeights.put("EVALUATOR:" + weight.evaluatorCode(), weight.weight()));
            var topLevelPercentages = normalizePercentWeights(topLevelWeights);
            exactGroups = definition.groups().stream().filter(group -> groupIds.contains(group.groupId()))
                .map(group -> new ScoreGroup(group.groupId(), group.label(), topLevelPercentages.get("GROUP:" + group.groupId()), group.order(), group.aggregation(), group.participatesInCalculation(), group.enabled())).toList();
            Map<String, Integer> evaluatorPercentages = new HashMap<>();
            for (String group : groupIds)
                evaluatorPercentages.putAll(normalizePercentWeights(exactFormulaBindings.stream()
                    .filter(weight -> group.equals(weight.groupId())).collect(Collectors.toMap(EvaluatorWeight::evaluatorCode, EvaluatorWeight::weight))));
            exactFormulaBindings = exactFormulaBindings.stream().map(weight -> new EvaluatorWeight(weight.evaluatorCode(), weight.evaluatorVersionId(),
                weight.groupId(), weight.groupId() == null
                ? topLevelPercentages.get("EVALUATOR:" + weight.evaluatorCode())
                : evaluatorPercentages.get(weight.evaluatorCode()), weight.aggregation(), weight.participatesInCalculation(), weight.enabled())).toList();
        }
        ScoreFormulaDefinition exactDefinition = new ScoreFormulaDefinition(
            definition.schemaVersion(),
            definition.reducer(),
            exactGroups,
            exactFormulaBindings,
            definition.missingResultPolicy(),
            definition.minimumCoverage(),
            definition.displayBands(),
            definition.roundingPolicy(),
            definition.scoreBandOverrides()
        );
        return new ScoreFormulaSnapshot(
            base.snapshotVersion(),
            base.engineVersion(),
            exactDefinition,
            digest(exactDefinition)
        );
    }

    /**
     * Native Golden worker boundary; preserves the full independent-control admission and exact persisted actor.
     */
    public Mono<TestRun> launchIndependentControlForGoldenWorker(UUID projectId, UUID datasetId,
                                                                 String idempotencyKey, ExactSingleEvaluatorLaunchRequest request, UUID initiatedBy) {
        Objects.requireNonNull(initiatedBy, "initiatedBy");
        return launchExactSingleEvaluator(projectId, datasetId, idempotencyKey, request,
            initiatedBy.toString(), ExactLaunchPurpose.INDEPENDENT_CONTROL);
    }

    /**
     * New linked admission after DB-proven zero dispatch; never rewrites a FAILED run or re-resolves settings.
     */
    public Mono<TestRun> recoverIndependentControlForGoldenWorker(UUID projectId, UUID controlId, UUID initiatedBy) {
        String actor = Objects.requireNonNull(initiatedBy, "initiatedBy").toString();
        String key = "native-control-execution-recovery:" + Objects.requireNonNull(controlId, "controlId");
        return runs.requireNativeControlRecovery(projectId, controlId).flatMap(proof ->
            runs.findRun(projectId, proof.previousRunId())
                .filter(parent -> parent.status() == RunStatus.FAILED && parent.datasetRevisionId().equals(proof.revisionId()))
                .switchIfEmpty(Mono.error(failure(CONFLICT, "GOLDEN_CONTROL_EXECUTION_RECOVERY_NOT_PROVEN")))
                .flatMap(parent -> runs.loadRunPlan(projectId, parent.id()).flatMap(original -> {
                    StoredPublication publication = frozenPublication(parent, original);
                    Map<String, Object> marker = Map.of("controlId", controlId, "proofHash", proof.proofHash());
                    Mono<TestRun> create = Mono.defer(() -> assertFrozenControlAdmission(parent, publication, true)
                        .then(controlDependencies.observeFrozenForRecovery(projectId, publication.publication().bindings().getFirst(),
                            mapper.convertValue(original.get("admissionDependencies"), PushEvaluatorTestDependencies.class)))
                        .flatMap(observed -> {
                            Map<String, Object> plan = new LinkedHashMap<>(original);
                            plan.put("admissionDependencies", observed);
                            plan.put("nativeControlRecovery", marker);
                            return runs.createRun(new CreateRunCommand(
                                com.svedentsov.qa.pushquality.domain.PushStableIds.forFact(controlId, "execution-recovery", "v1"),
                                projectId, parent.datasetId(), parent.datasetRevisionId(), parent.suiteId(), parent.id(),
                                parent.profilePublicationId(), parent.profileId(), parent.profileVersion(), parent.executionPlanDigest(),
                                Map.copyOf(plan), digest(frozenPlanJson(Map.of("contract", "native-control-execution-recovery-v1",
                                "parentRunId", parent.id(), "runPlan", plan))), hash(key), Math.addExact(parent.attempt(), 1), actor, clock.instant()));
                        }));
                    // A lost acknowledgement resumes the stored observed admission, without another observation/capture.
                    return runs.findRunByKey(projectId, actor, hash(key)).switchIfEmpty(create)
                        .flatMap(child -> runs.loadRunPlan(projectId, child.id()).flatMap(plan -> {
                            Map<String, Object> unchanged = new LinkedHashMap<>(plan);
                            unchanged.remove("admissionDependencies");
                            unchanged.remove("nativeControlRecovery");
                            Map<String, Object> expected = new LinkedHashMap<>(original);
                            expected.remove("admissionDependencies");
                            if (!frozenPlanJson(marker).equals(frozenPlanJson(plan.get("nativeControlRecovery")))
                                || !frozenPlanJson(unchanged).equals(frozenPlanJson(expected))) {
                                return Mono.error(failure(CONFLICT, "GOLDEN_CONTROL_RECOVERY_FROZEN_PLAN_DRIFT"));
                            }
                            return resumeFrozenRetry(parent, child, plan);
                        }));
                })));
    }

    /**
     * Freezes normal UI-editable dataset items with the same content digest as the public revision command.
     */
    public Mono<DatasetRevision> createRevisionForGoldenWorker(UUID projectId, UUID datasetId, UUID revisionId,
                                                               long expectedRevision, UUID initiatedBy) {
        Objects.requireNonNull(initiatedBy, "initiatedBy");
        return datasets.findDataset(projectId, datasetId)
            .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE && dataset.purpose() == DatasetPurpose.HELD_OUT
                && dataset.revision() == expectedRevision)
            .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_REVISION_CONFLICT")))
            .flatMap(dataset -> datasets.listItems(projectId, datasetId)
                .filter(item -> item.lifecycle() == ItemLifecycle.ACTIVE && item.labelStatus() != LabelStatus.UNLABELED)
                .sort(Comparator.comparing(DatasetItem::createdAt).thenComparing(DatasetItem::id)).collectList()
                .filter(items -> items.size() >= MIN_INDEPENDENT_CONTROL_ITEMS)
                .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_INDEPENDENT_CONTROL_REVISION_NOT_READY")))
                .flatMap(items -> runs.createRevision(new CreateRevisionCommand(revisionId, projectId, datasetId, expectedRevision,
                        digest(items.stream().map(PushDatasetTestRunService::snapshot).toList()), initiatedBy.toString(), clock.instant()))
                    .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_REVISION_CONFLICT")))));
    }

    /**
     * Stable largest-remainder apportionment; selected positive weights sum to 100.
     */
    static Map<String, Integer> normalizePercentWeights(Map<String, Integer> weights) {
        if (weights.isEmpty() || weights.size() > 100 || weights.values().stream().anyMatch(weight -> weight == null || weight < 1 || weight > 100))
            throw new IllegalArgumentException("Exact score scope weights are invalid");
        int total = weights.values().stream().mapToInt(Integer::intValue).sum();
        Map<String, Integer> result = new TreeMap<>();
        weights.forEach((key, weight) -> result.put(key, 100 * weight / total));
        int remainder = 100 - result.values().stream().mapToInt(Integer::intValue).sum();
        var ranked = weights.keySet().stream().sorted(Comparator.<String>comparingInt(key -> 100 * weights.get(key) % total).reversed()
            .thenComparing(Comparator.naturalOrder())).toList();
        for (int index = 0; index < remainder; index++) result.compute(ranked.get(index), (key, value) -> value + 1);
        if (result.values().stream().anyMatch(weight -> weight < 1))
            throw new IllegalArgumentException("Exact score scope has a zero weight");
        return Map.copyOf(result);
    }

    private ScoreDecisionPolicySnapshot exactDecisionPolicy(ScoreDecisionPolicySnapshot base, ScoreFormulaSnapshot formula, List<EvaluatorBinding> bindings) {
        if (base == null || formula == null) return base;
        Set<String> evaluators = bindings.stream().map(EvaluatorBinding::evaluatorCode).collect(Collectors.toSet());
        Set<String> groups = formula.definition().groups().stream().map(ScoreGroup::groupId).collect(Collectors.toSet());
        List<ScoreFloorRule> floors = new ArrayList<>();
        for (var rule : base.definition().floorRules()) {
            Set<String> allowed = rule.scope() == ScoreFloorScope.GROUP ? groups : evaluators;
            var targets = rule.targets().stream().filter(allowed::contains).toList();
            if (!targets.isEmpty())
                floors.add(new ScoreFloorRule(rule.scope(), targets, rule.minimumScore(), rule.operator(), rule.onBreach(), rule.allowAdvisory(), rule.hardGate()));
        }
        var original = base.definition();
        var exact = new ScoreDecisionPolicy(original.schemaVersion(), original.rowVerdictBands(), floors, original.incompleteResultAction(),
            original.batchPolicy(), original.platformHardGatePolicyVersion(), original.zoneRules());
        exact.validateAgainst(formula.definition(), evaluators);
        return exact.equals(original) ? base : new ScoreDecisionPolicySnapshot(base.snapshotVersion(), exact, digest(exact));
    }

    private static EvaluatorBinding binding(
        StoredGlobalEvaluatorVersion version, EvaluatorBinding base
    ) {
        Map<ReferenceType, UUID> references = base.executionConfiguration()
            .inputs().stream()
            .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
            .collect(Collectors.toMap(
                input -> Objects.requireNonNull(input.referenceType()),
                input -> Objects.requireNonNull(input.referenceVersionId())
            ));
        var runtime = PushGlobalEvaluatorBindingConfiguration.bindPublishable(
            version, references
        );
        return new EvaluatorBinding(
            version.definition().evaluatorCode(),
            version.definition().familyCode(),
            CONFIGURABLE_EVALUATOR_EXECUTE,
            version.versionId(), version.version(),
            PushEvaluatorBindingDigest.calculate(version, runtime),
            Map.of(),
            "global-evaluator-version:" + version.versionId()
                + ":" + version.version(),
            version.promptDigest(), runtime
        );
    }

    private Map<String, Object> runPlan(
        StoredPublication publication,
        LaunchRunRequest request,
        RunTarget target
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "push-dataset-test-run-plan-v1");
        result.put("provisioningVersion", "push-dataset-provisioning-v1");
        result.put("storedPublication", publication);
        result.put("request", request);
        result.put("publicationId", publication.id());
        result.put("publication", publication.publication());
        result.put("executionPlanDigest",
            publication.publication().executionPlanDigest());
        result.put("target", Objects.requireNonNull(target, "target").name());
        return Map.copyOf(result);
    }

    private Mono<byte[]> csv(TestRun run, List<RevisionItemSnapshot> items) {
        if (run.purpose() != DatasetPurpose.SCREENING) {
            return Mono.just(csv(items));
        }
        return Flux.fromIterable(items)
            .concatMap(item -> {
                PushInput input = item.input();
                if (!input.hasScreeningSource()) {
                    return Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_SCREENING_SOURCE_LINEAGE_MISSING"
                    ));
                }
                return artifacts.readContentRevision(
                        run.projectId(), input.sourceRunId(),
                        input.artifactLocator()
                    )
                    .switchIfEmpty(Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_SCREENING_SOURCE_CONTENT_UNAVAILABLE"
                    )))
                    .map(content -> new RevisionItemSnapshot(
                        item.itemId(), item.ordinal(), item.itemRevision(),
                        item.name(), new PushInput(
                        content.title(), content.description(), "und", "PUSH",
                        "SCREENING", input.id(), content.insightTitle(),
                        content.insightDescription(), input.subjectGroupKey(),
                        input.sourceRunId(), input.artifactLocator()
                    ), item.oracle(), item.labelStatus()
                    ));
            })
            .collectList()
            .map(PushDatasetTestRunService::csv);
    }

    private static byte[] csv(List<RevisionItemSnapshot> items) {
        return PushDatasetInputCsvWriter.write(items.stream()
            .map(RevisionItemSnapshot::input).toList());
    }

    private Mono<PushActor> authorize(UUID projectId, String permission) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity));
    }

    private Mono<DatasetRevision> requireRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return runs.findRevision(projectId, datasetId, revisionId)
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_REVISION_NOT_FOUND")));
    }

    private Mono<TestRun> requireRun(UUID projectId, UUID runId) {
        return runs.findRun(projectId, runId)
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_TEST_RUN_NOT_FOUND")));
    }

    private Mono<TestRun> requireVisibleRun(UUID projectId, UUID runId) {
        return requireRun(projectId, runId)
            .filter(PushDatasetTestRunService::externallyVisible)
            .switchIfEmpty(Mono.error(failure(
                NOT_FOUND, "PUSH_DATASET_TEST_RUN_NOT_FOUND"
            )));
    }

    private static boolean externallyVisible(DatasetRevision revision) {
        return revision.purpose() != DatasetPurpose.SCREENING;
    }

    private static boolean externallyVisible(TestRun run) {
        return run.purpose() != DatasetPurpose.SCREENING;
    }

    private static LaunchRunRequest validate(LaunchRunRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.datasetRevisionId() == null
            || request.profilePublicationId() == null
            || request.evaluatorVersionOverrides().size() > MAX_EVALUATOR_VERSIONS) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_TEST_RUN_REQUEST_INVALID");
        }
        Set<String> codes = new HashSet<>();
        for (EvaluatorVersionSelection selection : request.evaluatorVersionOverrides()) {
            if (selection == null || selection.evaluatorVersionId() == null
                || selection.evaluatorCode() == null
                || !selection.evaluatorCode().matches("[A-Z][A-Z0-9_]{1,119}")
                || !codes.add(selection.evaluatorCode())) {
                throw failure(BAD_REQUEST,
                    "PUSH_DATASET_EVALUATOR_SELECTION_INVALID");
            }
        }
        return request;
    }

    private static ContaminationAttestationRequest validate(
        ContaminationAttestationRequest request
    ) {
        if (request == null || request.targetStatus() == null
            || request.targetStatus() == ContaminationStatus.UNKNOWN) {
            throw failure(
                BAD_REQUEST, "PUSH_DATASET_CONTAMINATION_STATUS_INVALID"
            );
        }
        String rationale = request.rationale() == null
            ? "" : request.rationale().trim();
        String reason = request.reasonCode() == null
            ? null : request.reasonCode().trim();
        if (rationale.isEmpty() || rationale.length() > 2000) {
            throw failure(
                BAD_REQUEST, "PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID"
            );
        }
        if (request.targetStatus() == ContaminationStatus.CLEAN) {
            if (reason != null && !reason.isEmpty()) {
                throw failure(
                    BAD_REQUEST, "PUSH_DATASET_CLEAN_REASON_MUST_BE_EMPTY"
                );
            }
            reason = null;
        } else if (reason == null
            || !reason.matches("[A-Z][A-Z0-9_]{2,159}")) {
            throw failure(
                BAD_REQUEST, "PUSH_DATASET_CONTAMINATION_REASON_INVALID"
            );
        }
        return new ContaminationAttestationRequest(
            request.targetStatus(), reason, rationale
        );
    }

    private static LaunchSuiteRequest validate(LaunchSuiteRequest request) {
        Objects.requireNonNull(request, "request");
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty() || name.length() > 160
            || request.profilePublicationId() == null
            || request.datasets().isEmpty()
            || request.datasets().size() > MAX_SUITE_DATASETS
            || request.datasets().stream().anyMatch(selection ->
            selection == null || selection.datasetId() == null
                || selection.datasetRevisionId() == null)) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_TEST_SUITE_REQUEST_INVALID");
        }
        validate(new LaunchRunRequest(
            request.datasets().getFirst().datasetRevisionId(),
            request.profilePublicationId(), request.evaluatorVersionOverrides()
        ));
        return request;
    }

    private String digest(Object value) {
        try {
            byte[] bytes = mapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
            );
        } catch (Exception error) {
            throw new IllegalStateException("Could not fingerprint dataset run", error);
        }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash idempotency key", error);
        }
    }

    private static Map<String, Object> snapshot(DatasetItem item) {
        return Map.of(
            "id", item.id(), "revision", item.revision(), "name", item.name(),
            "input", item.input(), "oracle", item.oracle(),
            "labelStatus", item.labelStatus()
        );
    }

    private static long datasetRevision(String ifMatch) {
        if (ifMatch == null) throw failure(PRECONDITION_REQUIRED,
            "PUSH_DATASET_IF_MATCH_REQUIRED");
        Matcher matcher = DATASET_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) throw failure(PRECONDITION_FAILED,
            "PUSH_DATASET_IF_MATCH_INVALID");
        return Long.parseLong(matcher.group(1));
    }

    private static String requiredHeader(String value, String name) {
        if (value == null || value.isBlank() || value.trim().length() > 200) {
            throw failure(PRECONDITION_REQUIRED,
                "PUSH_DATASET_" + name.toUpperCase(Locale.ROOT)
                    .replace('-', '_') + "_REQUIRED");
        }
        return value.trim();
    }

    private String bindingSha256(EvaluatorBinding binding) {
        return new PushEvaluatorQualityCanonicalizer(mapper).sha256(binding);
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank()) {
            return identity.username().orElse(null).trim();
        }
        throw failure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind, String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private static String safeCode(Throwable error) {
        String code = error.getMessage();
        return code != null && code.matches("[A-Z][A-Z0-9_]{2,119}")
            ? code : "PUSH_DATASET_TEST_RUN_FAILED";
    }

    private static long derivedProfileVersion(String executionPlanDigest) {
        long discriminator = Long.parseUnsignedLong(
            executionPlanDigest.substring(0, 8),
            16
        );
        return 1_000_000_000L + discriminator % 1_000_000_000L;
    }

    private static void logProvisionFailure(TestRun run, Throwable error) {
        LOGGER.warn(
            "Dataset test run provisioning failed run_id={}",
            run.id(), error
        );
    }

}
