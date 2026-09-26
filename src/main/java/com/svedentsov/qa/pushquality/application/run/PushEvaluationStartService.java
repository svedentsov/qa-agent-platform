package com.svedentsov.qa.pushquality.application.run;

import com.svedentsov.qa.pushquality.application.*;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadDraftStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadPreflightStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushUploadNormalizerPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushExecutionIdentityPort;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.*;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

@Service
public final class PushEvaluationStartService {

    private final PushProjectScopeAuthorizer authorizer;
    private final PushExecutionIdentityPort executionIdentities;
    private final PushRunRepositoryPort repository;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;
    private final PushQualityTelemetryPort telemetry;
    private final PushReferenceSnapshotPort referenceSnapshots;
    private final PushProfileRuntimeSnapshotResolver profileRuntime;
    private final PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles;
    private final PushEvaluatorProfileDefaultService evaluatorDefaults;

    @Autowired
    public PushEvaluationStartService(
        PushProjectScopeAuthorizer authorizer,
        PushExecutionIdentityPort executionIdentities,
        PushRunRepositoryPort repository,
        ObjectMapper objectMapper,
        Clock clock,
        PushQualityTelemetryPort telemetry,
        PushReferenceSnapshotPort referenceSnapshots,
        PushProfileRuntimeSnapshotResolver profileRuntime,
        PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles,
        PushEvaluatorProfileDefaultService evaluatorDefaults
    ) {
        this.authorizer = authorizer;
        this.executionIdentities = Objects.requireNonNull(executionIdentities, "executionIdentities");
        this.repository = repository;
        this.canonicalMapper = objectMapper.copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.clock = clock;
        this.telemetry = telemetry;
        this.referenceSnapshots = Objects.requireNonNull(referenceSnapshots, "referenceSnapshots");
        this.profileRuntime = Objects.requireNonNull(profileRuntime, "profileRuntime");
        this.evaluatorRuntimeProfiles = Objects.requireNonNull(evaluatorRuntimeProfiles, "evaluatorRuntimeProfiles");
        this.evaluatorDefaults = Objects.requireNonNull(evaluatorDefaults, "evaluatorDefaults");
    }

    public Mono<Run> readForTrustedWorker(UUID projectId, UUID runId, String actorId) {
        String actor = trustedWorkerActor(actorId);
        return repository.findById(runId)
            .filter(run -> run.projectId().equals(projectId) && run.ownerId().equals(actor))
            .switchIfEmpty(Mono.error(new PushQualityFailure(FailureKind.NOT_FOUND, "PUSH_DATASET_OPERATIONAL_RUN_NOT_FOUND")));
    }

    public Mono<StartCommit> prepareStartForTrustedWorker(UUID projectId, UUID runId, String ifMatch,
                                                          String key, StartRequest request, StoredPublication publication, String actorId) {
        return prepareTrustedStart(projectId, runId, ifMatch, key, request, publication, actorId,
            (stored, now) -> profileRuntime.resolveConfigurable(projectId, stored, PushProfileSemanticVersionPins.baseline(), now));
    }

    public Mono<StartCommit> prepareIndependentControlStartForTrustedWorker(UUID projectId, UUID runId, String ifMatch,
                                                                            String key, StartRequest request, StoredPublication publication, PushEvaluatorTestDependencies dependencies, String actorId) {
        Objects.requireNonNull(dependencies, "dependencies");
        return prepareTrustedStart(projectId, runId, ifMatch, key, request, publication, actorId,
            (stored, now) -> Mono.fromCallable(() -> DefaultPushProfileRuntimeSnapshotResolver.frozenControlSnapshot(projectId, stored, dependencies, now)));
    }

    private Mono<StartCommit> prepareTrustedStart(UUID projectId, UUID runId, String ifMatch,
                                                  String key, StartRequest request, StoredPublication publication, String actorId,
                                                  BiFunction<StoredPublication, Instant, Mono<ProfileRuntimeSnapshot>> runtimeSnapshot) {
        String actor = trustedWorkerActor(actorId);
        requireHeader(key, "Idempotency-Key");
        Mono<StartCommit> preparedStart = readForTrustedWorker(projectId, runId, actor)
            .flatMap(run -> validateTrustedPublication(run, ifMatch, request, publication)
                .flatMap(stored -> Mono.defer(() -> {
                    var pins = PushProfileSemanticVersionPins.baseline();
                    Instant now = clock.instant();
                    return runtimeSnapshot.apply(stored, now)
                        .flatMap(runtime -> prepareStartWithResolvedRuntime(new AuthorizedRun(run, actor), request, key,
                            stored.publication().profileId(), Math.toIntExact(stored.publication().profileVersion()),
                            stored.publication().runtimeConfiguration().profileConfigFingerprint(), pins, runtime, now));
                })));
        return executionIdentities.underServerInternalActor(
            actor,
            projectId,
            preparedStart
        );
    }

    public Mono<Run> commitPreparedStartForTrustedWorker(StartCommit commit, String actorId) {
        String actor = trustedWorkerActor(actorId);
        if (!actor.equals(commit.ownerId())) {
            return Mono.error(new PushQualityFailure(FailureKind.CONFLICT, "PUSH_DATASET_START_IDENTITY_CONFLICT"));
        }
        Mono<Run> committedStart = readForTrustedWorker(commit.projectId(), commit.runId(), actor).flatMap(run -> {
            if (run.startedAt() != null) {
                if (!Objects.equals(run.idempotencyKeyHash(), commit.idempotencyKeyHash())
                    || !Objects.equals(run.configFingerprint(), commit.configFingerprint())
                    || !Objects.equals(run.profileId(), commit.profileId())
                    || !Objects.equals(run.profileVersion(), commit.profileVersion())) {
                    return Mono.error(new PushQualityFailure(FailureKind.CONFLICT, "PUSH_DATASET_START_IDENTITY_CONFLICT"));
                }
                return repository.matchesPreparedStart(commit).filter(Boolean.TRUE::equals)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(FailureKind.CONFLICT, "PUSH_DATASET_START_IDENTITY_CONFLICT")))
                    .thenReturn(run);
            }
            return repository.start(commit);
        });
        return executionIdentities.underServerInternalActor(
            actor,
            commit.projectId(),
            committedStart
        );
    }

    public Flux<EvaluationProfileOption> listPublishedProfiles(
        UUID projectId
    ) {
        return authorizer.requireProjectAccess(projectId)
            .thenMany(repository.listPublishedProfiles(projectId));
    }

    public Mono<Run> startWithConfigurableProfile(
        UUID runId,
        String ifMatch,
        String idempotencyKey,
        StartRequest request
    ) {
        requireHeader(ifMatch, "If-Match");
        requireHeader(idempotencyKey, "Idempotency-Key");
        Objects.requireNonNull(request, "request");

        return startWithValidatedConfigurableProfile(
            runId,
            idempotencyKey,
            request,
            (run, startRequest) -> validateConfigurableStartRequest(
                run, ifMatch, startRequest
            )
        );
    }

    public Mono<Run> startWithTrustedPublication(
        UUID runId,
        String ifMatch,
        String idempotencyKey,
        StartRequest request,
        StoredPublication storedPublication
    ) {
        requireHeader(ifMatch, "If-Match");
        requireHeader(idempotencyKey, "Idempotency-Key");
        Objects.requireNonNull(request, "request");
        StoredPublication stored = Objects.requireNonNull(
            storedPublication,
            "storedPublication"
        );
        return startWithValidatedConfigurableProfile(
            runId,
            idempotencyKey,
            request,
            (run, startRequest) -> validateTrustedPublication(
                run, ifMatch, startRequest, stored
            )
        );
    }

    public Mono<Run> startWithTrustedPublicationForWorker(
        UUID runId,
        String ifMatch,
        String idempotencyKey,
        StartRequest request,
        StoredPublication storedPublication,
        String actorId
    ) {
        requireHeader(ifMatch, "If-Match");
        requireHeader(idempotencyKey, "Idempotency-Key");
        Objects.requireNonNull(request, "request");
        StoredPublication stored = Objects.requireNonNull(
            storedPublication,
            "storedPublication"
        );
        return startWithValidatedConfigurableProfileForWorker(
            runId,
            idempotencyKey,
            request,
            trustedWorkerActor(actorId),
            (run, startRequest) -> validateTrustedPublication(
                run, ifMatch, startRequest, stored
            )
        );
    }

    public Flux<EvaluationProfileOption> listConfigurableProfiles(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return currentEvaluatorDefault(projectId)
            .map(PushEvaluatorProfileDefaultService.DefaultSelection::publication)
            .map(stored -> {
                var publication = stored.publication();
                var runtime = publication.runtimeConfiguration();
                return new EvaluationProfileOption(
                    publication.profileId(),
                    runtime.profileFamilyId(),
                    "Configurable: " + runtime.profileSchemaVersion(),
                    Math.toIntExact(publication.profileVersion()),
                    true,
                    runtime.requestedAiMode()
                );
            })
            .flux();
    }

    private Mono<Run> startWithValidatedConfigurableProfile(
        UUID runId,
        String idempotencyKey,
        StartRequest request,
        BiFunction<Run, StartRequest, Mono<StoredPublication>> publicationValidator
    ) {
        return repository.findById(runId)
            .switchIfEmpty(Mono.error(new NotFoundException("Evaluation run not found")))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                .map(identity -> new AuthorizedRun(
                    run, identity.userId()
                )))
            .flatMap(authorized -> startWithValidatedConfigurableProfile(
                authorized, idempotencyKey, request, publicationValidator
            ));
    }

    private Mono<Run> startWithValidatedConfigurableProfileForWorker(
        UUID runId,
        String idempotencyKey,
        StartRequest request,
        String actorId,
        BiFunction<Run, StartRequest, Mono<StoredPublication>> publicationValidator
    ) {
        return repository.findById(runId)
            .switchIfEmpty(Mono.error(new NotFoundException(
                "Evaluation run not found"
            )))
            .flatMap(run -> executionIdentities.underServerInternalActor(
                actorId,
                run.projectId(),
                startWithValidatedConfigurableProfile(
                    new AuthorizedRun(run, actorId),
                    idempotencyKey,
                    request,
                    publicationValidator
                )
            ));
    }

    private Mono<Run> startWithValidatedConfigurableProfile(
        AuthorizedRun authorized,
        String idempotencyKey,
        StartRequest request,
        BiFunction<Run, StartRequest, Mono<StoredPublication>> publicationValidator
    ) {
        return publicationValidator.apply(authorized.run(), request)
            .flatMap(stored -> Mono.defer(() -> {
                var pins = PushProfileSemanticVersionPins.baseline();
                Run run = authorized.run();
                Instant startedAt = clock.instant();
                var publication = stored.publication();
                return profileRuntime.resolveConfigurable(
                        run.projectId(), stored, pins, startedAt
                    )
                    .flatMap(runtime -> startWithResolvedRuntime(
                        authorized, request, idempotencyKey,
                        publication.profileId(),
                        Math.toIntExact(publication.profileVersion()),
                        publication.runtimeConfiguration()
                            .profileConfigFingerprint(),
                        pins, runtime, startedAt
                    ));
            }));
    }

    private Mono<Run> startWithResolvedRuntime(AuthorizedRun authorized, StartRequest request,
                                               String idempotencyKey, UUID profileId, int profileVersion, String profileFingerprint,
                                               SemanticVersionSnapshot pins, ProfileRuntimeSnapshot runtime, Instant startedAt) {
        return prepareStartWithResolvedRuntime(authorized, request, idempotencyKey, profileId, profileVersion,
            profileFingerprint, pins, runtime, startedAt).flatMap(commit -> telemetry.observe(
            Operation.EXPLICIT_START,
            DiagnosticContext.run(commit.semanticApprovalId(), commit.runId(), commit.projectId(), profileVersion, Stage.START),
            repository.start(commit)));
    }

    private Mono<StartCommit> prepareStartWithResolvedRuntime(
        AuthorizedRun authorized,
        StartRequest request,
        String idempotencyKey,
        UUID profileId,
        int profileVersion,
        String profileFingerprint,
        SemanticVersionSnapshot pins,
        ProfileRuntimeSnapshot runtime,
        Instant startedAt
    ) {
        Run run = authorized.run();
        SemanticVersionSnapshot effectivePins =
            PushProfileSemanticVersionPins.rebase(pins, runtime);
        return referenceSnapshot(run, request, startedAt).flatMap(reference -> {
            Map<String, Object> inputSnapshot = inputSnapshot(
                run, request, profileId, profileVersion, profileFingerprint,
                effectivePins, runtime, reference
            );
            String inputHash = hash(canonicalBytes(inputSnapshot));
            String configHash = hash(canonicalBytes(configurationSnapshot(inputSnapshot)));
            UUID correlationId = UUID.randomUUID();
            StartCommit commit = new StartCommit(
                run.id(), run.projectId(), authorized.actorId(), run.version(),
                profileId, profileVersion, inputSnapshot, inputHash,
                configHash, correlationId,
                hash(idempotencyKey.trim().getBytes(StandardCharsets.UTF_8)),
                startedAt
            );
            return Mono.just(commit);
        });
    }

    public Mono<Run> status(UUID runId) {
        return repository.findById(runId)
            .switchIfEmpty(Mono.error(new NotFoundException("Evaluation run not found")))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId()).thenReturn(run));
    }

    private Mono<StoredPublication> validateConfigurableStartRequest(
        Run run,
        String ifMatch,
        StartRequest request
    ) {
        return validateStartPreconditions(run, ifMatch, request)
            .then(Mono.defer(() -> currentEvaluatorDefault(run.projectId())
                .map(PushEvaluatorProfileDefaultService.DefaultSelection::publication)
                .filter(selected -> request.evaluationProfileId().equals(
                    selected.publication().profileId()
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    FailureKind.UNPROCESSABLE_ENTITY,
                    "CONFIGURABLE_EVALUATOR_PUBLICATION_REQUIRED"
                )))
            ));
    }

    private Mono<StoredPublication> validateTrustedPublication(
        Run run,
        String ifMatch,
        StartRequest request,
        StoredPublication stored
    ) {
        return validateStartPreconditions(run, ifMatch, request)
            .then(Mono.defer(() -> {
                var publication = stored.publication();
                if (!run.projectId().equals(publication.projectId())
                    || !request.evaluationProfileId().equals(
                    publication.profileId()
                )
                    || !publication.hasStandaloneRuntimeConfiguration()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.UNPROCESSABLE_ENTITY,
                        "CONFIGURABLE_EVALUATOR_PUBLICATION_REQUIRED"
                    ));
                }
                return Mono.just(stored);
            }));
    }

    private Mono<PushEvaluatorProfileDefaultService.DefaultSelection>
    currentEvaluatorDefault(UUID projectId) {
        return evaluatorDefaults.current(projectId);
    }

    private static Mono<Void> validateStartPreconditions(
        Run run,
        String ifMatch,
        StartRequest request
    ) {
        if (expiredDraft(run)) {
            return Mono.error(new PushQualityFailure(
                FailureKind.GONE,
                "DRAFT_EXPIRED"
            ));
        }
        if (run.status() == RunStatus.UPLOADED && !run.etag().equals(ifMatch.trim())) {
            return Mono.error(new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "DRAFT_VERSION_MISMATCH"
            ));
        }
        if (run.preflight().status() == PreflightStatus.INVALID_SCHEMA
            || !PushCandidateInputContract.SCHEMA_VERSION.equals(
            run.preflight().inputSchema().schemaVersion()
        )) {
            return Mono.error(new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "INPUT_SCHEMA_INVALID"
            ));
        }
        try {
            effectiveInputSchema(run, request);
        } catch (IllegalArgumentException error) {
            return Mono.error(new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_MAPPING_INVALID"
            ));
        }
        return Mono.empty();
    }

    private static InputSchemaSnapshot effectiveInputSchema(
        Run run,
        StartRequest request
    ) {
        ColumnMapping mapping = request.columnMapping() == null
            ? run.preflight().inputSchema().columnMapping()
            : request.columnMapping();
        if (!mapping.complete() || !mapping.distinct()) {
            throw new IllegalArgumentException(
                "required push fields and selected optional v2 fields require distinct CSV headers"
            );
        }
        return InputSchemaSnapshot.fromHeaders(
            run.preflight().headers(),
            mapping
        );
    }

    private static boolean expiredDraft(Run run) {
        return run.status() == RunStatus.CANCELLED
            && run.startedAt() == null
            && "DRAFT_EXPIRED".equals(run.failureCode());
    }

    private Map<String, Object> inputSnapshot(
        Run run,
        StartRequest request,
        UUID profileId,
        long profileVersion,
        String profileFingerprint,
        SemanticVersionSnapshot semanticPins,
        ProfileRuntimeSnapshot profileRuntime,
        Optional<ReferenceSnapshot> referenceSnapshot
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", "push-input-snapshot-v5");
        snapshot.put("runId", run.id().toString());
        snapshot.put("projectId", run.projectId().toString());
        snapshot.put("sourceSha256", run.sourceSha256());
        snapshot.put("inputSchema", effectiveInputSchema(run, request));
        snapshot.put("evaluationProfileId", profileId.toString());
        snapshot.put("evaluationProfileVersion", profileVersion);
        snapshot.put("evaluationProfileFingerprint", profileFingerprint);
        snapshot.put("profileRuntime", profileRuntime);
        snapshot.put(
            "profileRuntimeCommand",
            PushEvaluationSnapshotSupport.stableProfileRuntime(profileRuntime)
        );
        snapshot.put("semanticVersions", semanticVersions(semanticPins));
        if (request.campaignContext() != null) {
            snapshot.put("campaignContext", request.campaignContext());
        }
        referenceSnapshot.ifPresent(reference -> {
            snapshot.put(
                "referenceSnapshotId",
                reference.id().toString()
            );
            snapshot.put(
                "referenceSnapshotVersion",
                reference.version()
            );
            snapshot.put(
                "referenceSnapshotHash",
                reference.payloadHash()
            );
            snapshot.put(
                "referenceSchemaVersion",
                reference.payload().schemaVersion()
            );
        });
        return Map.copyOf(snapshot);
    }

    private static Map<String, Object> configurationSnapshot(
        Map<String, Object> inputSnapshot
    ) {
        Map<String, Object> configuration = new LinkedHashMap<>();
        configuration.put(
            "schemaVersion",
            "push-evaluation-configuration-v2"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "inputSchema"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileId"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileVersion"
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "evaluationProfileFingerprint"
        );
        configuration.put(
            "profileRuntime",
            inputSnapshot.containsKey("profileRuntimeCommand")
                ? inputSnapshot.get("profileRuntimeCommand")
                : Objects.requireNonNull(
                inputSnapshot.get("profileRuntime"),
                "Missing configuration value: profileRuntime"
            )
        );
        copyRequiredConfigurationValue(
            inputSnapshot,
            configuration,
            "semanticVersions"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "campaignContext"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotId"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotVersion"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSnapshotHash"
        );
        copyOptionalConfigurationValue(
            inputSnapshot,
            configuration,
            "referenceSchemaVersion"
        );
        return Map.copyOf(configuration);
    }

    private static void copyRequiredConfigurationValue(
        Map<String, Object> source,
        Map<String, Object> target,
        String key
    ) {
        target.put(
            key,
            Objects.requireNonNull(
                source.get(key),
                "Missing configuration value: " + key
            )
        );
    }

    private static void copyOptionalConfigurationValue(
        Map<String, Object> source,
        Map<String, Object> target,
        String key
    ) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private Mono<Optional<ReferenceSnapshot>> referenceSnapshot(
        Run run,
        StartRequest request,
        Instant startedAt
    ) {
        if (request.referenceSnapshotId() == null) {
            return Mono.just(Optional.empty());
        }
        return referenceSnapshots.find(
                run.projectId(),
                request.referenceSnapshotId()
            )
            .switchIfEmpty(Mono.error(new NotFoundException(
                "Push reference snapshot not found"
            )))
            .flatMap(snapshot -> snapshot.effectiveAt(startedAt)
                ? Mono.just(Optional.of(snapshot))
                : Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "REFERENCE_SNAPSHOT_NOT_EFFECTIVE"
            )));
    }

    private static Map<String, Object> semanticVersions(
        SemanticVersionSnapshot pins
    ) {
        SemanticVersionSnapshot required = Objects.requireNonNull(
            pins,
            "semanticPins"
        );
        Map<String, Object> versions = new LinkedHashMap<>();
        versions.put("promptVersion", required.promptVersion());
        versions.put("rubricVersion", required.rubricVersion());
        versions.put(
            "modelCapabilityProfileVersion",
            required.modelCapabilityProfileVersion()
        );
        versions.put("modelFingerprint", required.modelFingerprint());
        return java.util.Collections.unmodifiableMap(versions);
    }

    private byte[] canonicalBytes(Object value) {
        try {
            return canonicalMapper.writeValueAsBytes(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not canonicalize Push Quality input", exception);
        }
    }

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void requireHeader(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                name + " header is required"
            );
        }
    }

    private static String trustedWorkerActor(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                "trusted worker actor is required"
            );
        }
        return value.trim();
    }

private record AuthorizedRun(Run run, String actorId) {
    }
}
