package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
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
    private static final String EVALUATOR_QUALITY_WORKER_ACTOR =
        "push-evaluator-quality-comparison-worker-v1";
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetPort datasets;
    private final PushDatasetTestRunPort runs;
    private final PushEvaluatorProfilePublicationPort publications;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorPromptLineageCompiler promptLineages;
    private final PushEvaluationApplicationService operationalRuns;
    private final PushArtifactStorePort artifacts;
    private final Clock clock;
    private final ObjectMapper mapper;

    public PushDatasetTestRunService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetPort datasets,
        PushDatasetTestRunPort runs,
        PushEvaluatorProfilePublicationPort publications,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorPromptLineageCompiler promptLineages,
        PushEvaluationApplicationService operationalRuns,
        PushArtifactStorePort artifacts,
        Clock clock,
        ObjectMapper mapper
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.publications = Objects.requireNonNull(publications, "publications");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.promptLineages = Objects.requireNonNull(
            promptLineages,
            "promptLineages"
        );
        this.operationalRuns = Objects.requireNonNull(operationalRuns, "operationalRuns");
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
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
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
                    )))));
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
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .thenMany(runs.listRevisions(projectId, datasetId)
                .filter(PushDatasetTestRunService::externallyVisible));
    }

    public Mono<DatasetRevision> getRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireRevision(projectId, datasetId, revisionId)
                .filter(PushDatasetTestRunService::externallyVisible)
                .switchIfEmpty(Mono.error(failure(
                    NOT_FOUND, "PUSH_DATASET_REVISION_NOT_FOUND"
                ))));
    }

    public Flux<TestRun> listRuns(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .thenMany(runs.listRuns(projectId, datasetId)
                .filter(PushDatasetTestRunService::externallyVisible));
    }

    public Mono<TestRun> getRun(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireVisibleRun(projectId, runId));
    }

    public Flux<TestRunItem> listRunItems(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireVisibleRun(projectId, runId))
            .flatMapMany(run -> runs.listRunItems(projectId, runId)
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
     * Internal approval-grade launch. Unlike public V1 override semantics, the
     * selected evaluator is inclusive: the derived publication contains one
     * binding and the normalized binding is durably written before execution.
     */
    public Mono<TestRun> launchExactSingleEvaluator(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request
    ) {
        return authorize(projectId, PUSH_QUALITY_EVALUATOR_APPROVE)
            .flatMap(identity -> launchExactSingleEvaluator(
                projectId, datasetId, idempotencyKey, request, actor(identity)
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
            EVALUATOR_QUALITY_WORKER_ACTOR
        );
    }

    private Mono<TestRun> launchExactSingleEvaluator(
        UUID projectId,
        UUID datasetId,
        String idempotencyKey,
        ExactSingleEvaluatorLaunchRequest request,
        String runActor
    ) {
        Objects.requireNonNull(request, "request");
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        String actor = Objects.requireNonNull(runActor, "runActor");
        LaunchRunRequest planRequest = new LaunchRunRequest(
            request.datasetRevisionId(),
            request.profilePublicationId(),
            List.of(request.evaluatorVersion())
        );
        return Mono.zip(
                requireRevision(
                    projectId, datasetId, request.datasetRevisionId()
                ),
                resolveExactPublication(projectId, request, actor)
            ).flatMap(parts -> {
                DatasetRevision revision = parts.getT1();
                StoredPublication publication = parts.getT2();
                EvaluatorBinding exact = publication.publication().bindings()
                    .getFirst();
                String fingerprint = digest(Map.of(
                    "contractVersion", "push-dataset-exact-single-evaluator-v1",
                    "datasetRevisionId", revision.id(),
                    "publication", publication.publication(),
                    "evaluatorVersionId", exact.evaluatorVersionId()
                ));
                Map<String, Object> plan = runPlan(publication, planRequest);
                return runs.createRun(new CreateRunCommand(
                        UUID.randomUUID(), projectId, datasetId, revision.id(),
                        null, null, publication.id(),
                        publication.publication().profileId(),
                        publication.publication().profileVersion(),
                        publication.publication().executionPlanDigest(),
                        plan, fingerprint, hash(key), 1,
                        actor, clock.instant()
                    ))
                    .flatMap(run -> persistExactBinding(run, exact)
                        .then(run.status() == RunStatus.PREPARING
                                && run.operationalRunId() == null
                            ? provisionOperationalRun(run, publication, key)
                            : Mono.just(run)));
            })
            .onErrorMap(IllegalArgumentException.class,
                error -> failure(BAD_REQUEST, safeCode(error)));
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
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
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
                Map<String, Object> plan = runPlan(publication, valid);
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
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
            .then(requireVisibleRun(projectId, runId))
            .filter(run -> run.status() == RunStatus.FAILED
                || run.status() == RunStatus.PARTIAL)
            .switchIfEmpty(Mono.error(failure(CONFLICT,
                "PUSH_DATASET_TEST_RUN_NOT_RETRYABLE")))
            .flatMap(previous -> runs.loadRunPlan(projectId, runId)
                .map(plan -> mapper.convertValue(
                    plan.get("request"), LaunchRunRequest.class
                ))
                .flatMap(request -> launch(
                    projectId, previous.datasetId(), previous.suiteId(),
                    previous.id(), previous.attempt() + 1,
                    idempotencyKey, request
                )));
    }

    public Mono<TestSuite> launchSuite(
        UUID projectId, String idempotencyKey, LaunchSuiteRequest request
    ) {
        String key = requiredHeader(idempotencyKey, "Idempotency-Key");
        LaunchSuiteRequest valid = validate(request);
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
            .flatMap(identity -> Flux.fromIterable(valid.datasets())
                .concatMap(selection -> requireRevision(
                    projectId, selection.datasetId(),
                    selection.datasetRevisionId()
                ))
                .then(resolvePublication(projectId, new LaunchRunRequest(
                    valid.datasets().getFirst().datasetRevisionId(),
                    valid.profilePublicationId(), valid.evaluatorVersions()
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
                            valid.evaluatorVersions()
                        )
                    ))
                .then(runs.refreshSuite(projectId, suite.id(), clock.instant())));
    }

    public Mono<TestSuite> getSuite(UUID projectId, UUID suiteId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(runs.findSuite(projectId, suiteId))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_TEST_SUITE_NOT_FOUND")));
    }

    private Mono<TestRun> provisionOperationalRun(
        TestRun run, StoredPublication publication, String idempotencyKey
    ) {
        return runs.loadRevisionItems(run.datasetRevisionId()).collectList()
            .flatMap(items -> {
                if (items.isEmpty()) {
                    throw failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_REVISION_EMPTY"
                    );
                }
                return csv(run, items).flatMap(csv -> {
                    var buffer = DefaultDataBufferFactory.sharedInstance.wrap(csv);
                    return operationalRuns.uploadForTrustedWorker(
                        run.projectId(),
                        new PushUploadSource(
                            "dataset-run-" + run.id() + ".csv",
                            Mono.just(buffer)
                        ),
                        EVALUATOR_QUALITY_WORKER_ACTOR
                    )
                    .flatMap(draft -> operationalRuns
                        .startWithTrustedPublicationForWorker(
                        draft.id(), draft.etag(),
                        "dataset-run:" + idempotencyKey,
                        new StartRequest(
                            publication.publication().profileId(),
                            "dataset-test-run:" + run.id()
                        ),
                        publication,
                        EVALUATOR_QUALITY_WORKER_ACTOR
                    ))
                    .flatMap(started -> runs.attachOperationalRun(
                        run.projectId(), run.id(), run.revision(),
                        started.id(), clock.instant()
                    ));
                });
            })
            .onErrorResume(error -> {
                logProvisionFailure(run, error);
                return runs.failRun(
                        run.projectId(), run.id(), run.revision(),
                        safeCode(error), clock.instant()
                    )
                    .switchIfEmpty(Mono.error(error));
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
            .flatMap(base -> request.evaluatorVersions().isEmpty()
                ? Mono.just(base)
                : explicitPublication(base, request.evaluatorVersions(), actor));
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
            .flatMap(base -> base.publication().bindings().stream()
                .filter(binding -> binding.evaluatorCode().equals(
                    selection.evaluatorCode()
                ))
                .findFirst()
                .map(existing -> Mono.just(existing)
                    .filter(binding -> binding.evaluatorVersionId().equals(
                        selection.evaluatorVersionId()
                    ))
                    .switchIfEmpty(evaluators.findVersion(
                            selection.evaluatorCode(),
                            selection.evaluatorVersionId()
                        )
                        .filter(version -> version.definition().lifecycleState()
                            == LifecycleState.ACTIVE)
                        .switchIfEmpty(Mono.error(failure(
                            UNPROCESSABLE_ENTITY,
                            "PUSH_DATASET_EVALUATOR_VERSION_UNAVAILABLE"
                        )))
                        .map(version -> binding(version, existing)))
                    .flatMap(exact -> deriveExactPublication(
                        base, exact, actor
                    )))
                .orElseGet(() -> Mono.error(failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_EVALUATOR_NOT_IN_PROFILE"
                ))));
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
                RuntimeConfiguration runtime = exactRuntime(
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
                    exactProfileVersion(publicationDigest),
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

    private Mono<StoredPublication> explicitPublication(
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
                        RuntimeConfiguration runtime = exactRuntime(
                            base.publication().runtimeConfiguration(),
                            bindings,
                            lineage
                        );
                        PushEvaluatorExecutionPlan plan =
                            PushEvaluatorExecutionPlan.compileBindings(bindings);
                        String publicationDigest = digest(Map.of(
                            "derivationVersion",
                            "push-dataset-exact-publication-v2",
                            "executionPlanDigest", plan.digest(),
                            "runtimeConfiguration", runtime
                        ));
                        Publication publication = new Publication(
                            base.publication().publicationVersion(),
                            base.publication().projectId(),
                            base.publication().profileId(),
                            exactProfileVersion(publicationDigest),
                            bindings, plan.digest(),
                            base.publication().publishedAt(), runtime
                        );
                        return publications.append(publication, actor);
                    });
            });
    }

    private static RuntimeConfiguration exactRuntime(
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
        Map<String, Integer> exactWeights = bindings.stream()
            .collect(Collectors.toMap(
                EvaluatorBinding::evaluatorCode,
                ignored -> 1,
                (left, right) -> left,
                LinkedHashMap::new
            ));
        ProfileScorePolicy exactPolicy = new ProfileScorePolicy(
            exactWeights,
            basePolicy.rowThreshold(),
            basePolicy.batchThreshold(),
            basePolicy.reaction(),
            null
        );
        return new RuntimeConfiguration(
            required.snapshotVersion(),
            required.profileFamilyId(),
            required.profileSchemaVersion(),
            required.profileConfigFingerprint(),
            required.requestedAiMode(),
            exactPolicy,
            Objects.requireNonNull(lineage, "evaluatorPromptLineage")
        );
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
        var runtime = PushGlobalEvaluatorBindingConfiguration.bind(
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
        StoredPublication publication, LaunchRunRequest request
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "push-dataset-test-run-plan-v1");
        result.put("request", request);
        result.put("publicationId", publication.id());
        result.put("publication", publication.publication());
        result.put("executionPlanDigest",
            publication.publication().executionPlanDigest());
        return Map.copyOf(result);
    }

    private Mono<byte[]> csv(TestRun run, List<RevisionItemSnapshot> items) {
        if (run.purpose() != DatasetPurpose.SCREENING) {
            return Mono.just(csv(items));
        }
        return Flux.fromIterable(items)
            .concatMap(item -> {
                PushInput input = item.input();
                if (!input.hasEncryptedScreeningSource()) {
                    return Mono.error(failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_SCREENING_SOURCE_LINEAGE_MISSING"
                    ));
                }
                return artifacts.readContentRevision(
                        run.projectId(), input.sourceRunId(),
                        input.encryptedArtifactLocator()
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
                            input.sourceRunId(), input.encryptedArtifactLocator()
                        ), item.oracle(), item.labelStatus()
                    ));
            })
            .collectList()
            .map(PushDatasetTestRunService::csv);
    }

    private static byte[] csv(List<RevisionItemSnapshot> items) {
        StringBuilder csv = new StringBuilder(
            "id,insight_title,insight_description,push_title,push_text\r\n"
        );
        items.forEach(item -> {
            PushInput input = item.input();
            csv.append(quoted(datasetSubject(item)))
                .append(',').append(quoted(input.insightTitle()))
                .append(',').append(quoted(input.insightDescription()))
                .append(',').append(quoted(input.title()))
                .append(',').append(quoted(input.body()))
                .append("\r\n");
        });
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String datasetSubject(RevisionItemSnapshot item) {
        String id = item.input().id();
        if (id != null && !id.isBlank()) {
            return id;
        }
        String group = item.input().subjectGroupKey();
        if (group == null || group.isBlank()) {
            return null;
        }
        return "dataset-" + UUID.nameUUIDFromBytes(
            ("push-dataset-subject:" + group)
                .getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String quoted(String value) {
        String exact = value == null ? "" : value;
        return '"' + exact.replace("\"", "\"\"") + '"';
    }

    private Mono<RequestIdentity> authorize(UUID projectId, String permission) {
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
            || request.evaluatorVersions().size() > MAX_EVALUATOR_VERSIONS) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_TEST_RUN_REQUEST_INVALID");
        }
        Set<String> codes = new HashSet<>();
        for (EvaluatorVersionSelection selection : request.evaluatorVersions()) {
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
            request.profilePublicationId(), request.evaluatorVersions()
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

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null && !identity.username().isBlank()) {
            return identity.username().trim();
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

    private static long exactProfileVersion(String executionPlanDigest) {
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
