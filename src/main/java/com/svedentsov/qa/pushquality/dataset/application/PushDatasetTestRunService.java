package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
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
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

@Service
public final class PushDatasetTestRunService {

    private static final Pattern DATASET_ETAG = Pattern.compile(
        "\"push-dataset-([1-9][0-9]*)\""
    );
    private static final int MAX_SUITE_DATASETS = 20;
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetPort datasets;
    private final PushDatasetTestRunPort runs;
    private final PushEvaluatorProfilePublicationPort publications;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluationApplicationService operationalRuns;
    private final Clock clock;
    private final ObjectMapper mapper;

    public PushDatasetTestRunService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetPort datasets,
        PushDatasetTestRunPort runs,
        PushEvaluatorProfilePublicationPort publications,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluationApplicationService operationalRuns,
        Clock clock,
        ObjectMapper mapper
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.publications = Objects.requireNonNull(publications, "publications");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.operationalRuns = Objects.requireNonNull(operationalRuns, "operationalRuns");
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

    public Flux<DatasetRevision> listRevisions(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .thenMany(runs.listRevisions(projectId, datasetId));
    }

    public Mono<DatasetRevision> getRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireRevision(projectId, datasetId, revisionId));
    }

    public Flux<TestRun> listRuns(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .thenMany(runs.listRuns(projectId, datasetId));
    }

    public Mono<TestRun> getRun(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireRun(projectId, runId));
    }

    public Flux<TestRunItem> listRunItems(UUID projectId, UUID runId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireRun(projectId, runId))
            .flatMapMany(run -> runs.listRunItems(projectId, runId)
                .map(item -> run.purpose() == DatasetPurpose.HELD_OUT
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
            .flatMap(identity -> Mono.zip(
                requireRevision(projectId, datasetId, valid.datasetRevisionId()),
                resolvePublication(projectId, valid)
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
                        suiteId, parentRunId, valid.profilePublicationId(),
                        publication.publication().profileId(),
                        publication.publication().profileVersion(),
                        publication.publication().executionPlanDigest(),
                        plan, fingerprint, hash(key), attempt,
                        actor(identity), clock.instant()
                    ))
                    .flatMap(run -> run.status() == RunStatus.PREPARING
                            && run.operationalRunId() == null
                        ? provisionOperationalRun(run, publication, key)
                        : Mono.just(run));
            }))
            .onErrorMap(IllegalArgumentException.class,
                error -> failure(BAD_REQUEST, safeCode(error)));
    }

    public Mono<TestRun> retry(
        UUID projectId, UUID runId, String idempotencyKey
    ) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_EDIT)
            .then(requireRun(projectId, runId))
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
                )))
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
                RunContext context = context(items);
                byte[] csv = csv(items);
                var buffer = DefaultDataBufferFactory.sharedInstance.wrap(csv);
                return operationalRuns.upload(run.projectId(), new PushUploadSource(
                        "dataset-run-" + run.id() + ".csv", Mono.just(buffer)
                    ))
                    .flatMap(draft -> operationalRuns.startWithTrustedPublication(
                        draft.id(), draft.etag(),
                        "dataset-run:" + idempotencyKey,
                        new StartRequest(
                            new ColumnMapping("user_id", "title", "description"),
                            publication.publication().profileId(),
                            context.campaignType(), context.locale(),
                            context.platform(),
                            PushStableIds.forFact(
                                run.projectId(),
                                "push-dataset-provider-profile-v1",
                                context.platform()
                            ),
                            "dataset-test-run:" + run.id(), null
                        ),
                        publication
                    ))
                    .flatMap(started -> runs.attachOperationalRun(
                        run.projectId(), run.id(), run.revision(),
                        started.id(), clock.instant()
                    ));
            })
            .onErrorResume(error -> runs.failRun(
                    run.projectId(), run.id(), run.revision(),
                    safeCode(error), clock.instant()
                )
                .switchIfEmpty(Mono.error(error)));
    }

    private Mono<StoredPublication> resolvePublication(
        UUID projectId, LaunchRunRequest request
    ) {
        return publications.findById(projectId, request.profilePublicationId())
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_PROFILE_PUBLICATION_NOT_FOUND")))
            .flatMap(base -> request.evaluatorVersions().isEmpty()
                ? Mono.just(base)
                : explicitPublication(base, request.evaluatorVersions()));
    }

    private Mono<StoredPublication> explicitPublication(
        StoredPublication base,
        List<EvaluatorVersionSelection> selections
    ) {
        Map<String, EvaluatorBinding> baseBindings = base.publication().bindings()
            .stream().collect(Collectors.toMap(
                EvaluatorBinding::evaluatorCode, Function.identity()
            ));
        return Flux.fromIterable(selections)
            .concatMap(selection -> {
                EvaluatorBinding existing = baseBindings.get(selection.evaluatorCode());
                if (existing == null) {
                    return Mono.error(failure(UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_EVALUATOR_NOT_IN_PROFILE"));
                }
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
            .map(bindings -> {
                String promptDigest = digest(bindings.stream()
                    .map(binding -> Map.of(
                        "code", binding.evaluatorCode(),
                        "promptDigest", binding.promptDigest()
                    )).toList());
                RuntimeConfiguration runtime = base.publication()
                    .runtimeConfiguration()
                    .withEvaluatorPromptLineage(
                        EvaluatorPromptLineage.materialized(bindings, promptDigest)
                    );
                PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                    .compileBindings(bindings);
                Publication publication = new Publication(
                    base.publication().publicationVersion(),
                    base.publication().projectId(), base.publication().profileId(),
                    base.publication().profileVersion(), bindings, plan.digest(),
                    base.publication().publishedAt(), runtime
                );
                return new StoredPublication(
                    base.id(), publication, base.publishedBy(), base.persistedAt()
                );
            });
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

    private static RunContext context(List<RevisionItemSnapshot> items) {
        if (items.isEmpty()) {
            throw failure(UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_REVISION_EMPTY");
        }
        PushInput first = items.getFirst().input();
        boolean homogeneous = items.stream().map(RevisionItemSnapshot::input)
            .allMatch(input -> input.locale().equals(first.locale())
                && input.platform().equalsIgnoreCase(first.platform())
                && input.campaignType().equalsIgnoreCase(first.campaignType()));
        if (!homogeneous) {
            throw failure(UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_RUN_CONTEXT_MUST_BE_HOMOGENEOUS");
        }
        String platform = first.platform().toUpperCase(Locale.ROOT);
        String campaign = first.campaignType().toUpperCase(Locale.ROOT);
        if (!Set.of("ANDROID", "IOS").contains(platform)
            || !Set.of("PROMO", "REACTIVATION", "SERVICE").contains(campaign)) {
            throw failure(UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_RUN_CONTEXT_UNSUPPORTED");
        }
        return new RunContext(first.locale(), platform, campaign);
    }

    private static byte[] csv(List<RevisionItemSnapshot> items) {
        StringBuilder csv = new StringBuilder("user_id,title,description\r\n");
        items.forEach(item -> csv.append(quoted(item.itemId().toString()))
            .append(',').append(quoted(item.input().title()))
            .append(',').append(quoted(item.input().body())).append("\r\n"));
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String quoted(String value) {
        return '"' + value.replace("\"", "\"\"") + '"';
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

    private static LaunchRunRequest validate(LaunchRunRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.datasetRevisionId() == null
            || request.profilePublicationId() == null
            || request.evaluatorVersions().size() > 32) {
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

    private record RunContext(String locale, String platform, String campaignType) {
    }
}
