package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushUploadNormalizerPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadDraftStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.UploadPreflightStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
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
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

@Service
public final class PushEvaluationApplicationService {

    private final PushProjectScopeAuthorizer authorizer;
    private final PushArtifactStorePort artifactStore;
    private final PushCsvParserPort csvParser;
    private final PushUploadNormalizerPort uploadNormalizer;
    private final PushRunRepositoryPort repository;
    private final PushRunAuditPort audit;
    private final PushQualityAuditReceiptBoundary auditReceipts;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushQualityTelemetryPort telemetry;
    private final PushRowSemanticVersionPinProvider semanticPins;
    private final PushReferenceSnapshotPort referenceSnapshots;
    private final PushProfileRuntimeSnapshotResolver profileRuntime;
    private final PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles;
    private final PushEvaluatorProfileDefaultService evaluatorDefaults;

    @Autowired
    public PushEvaluationApplicationService(
        PushProjectScopeAuthorizer authorizer,
        PushArtifactStorePort artifactStore,
        PushCsvParserPort csvParser,
        PushUploadNormalizerPort uploadNormalizer,
        PushRunRepositoryPort repository,
        PushRunAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        ObjectMapper objectMapper,
        Clock clock,
        PushQualityMetricsPort metrics,
        PushQualityTelemetryPort telemetry,
        PushRowSemanticVersionPinProvider semanticPins,
        PushReferenceSnapshotPort referenceSnapshots,
        PushProfileRuntimeSnapshotResolver profileRuntime,
        PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles,
        PushEvaluatorProfileDefaultService evaluatorDefaults
    ) {
        this.authorizer = authorizer;
        this.artifactStore = artifactStore;
        this.csvParser = csvParser;
        this.uploadNormalizer = Objects.requireNonNull(
            uploadNormalizer,
            "uploadNormalizer"
        );
        this.repository = repository;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.canonicalMapper = objectMapper.copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.clock = clock;
        this.metrics = metrics;
        this.telemetry = telemetry;
        this.semanticPins = Objects.requireNonNull(
            semanticPins,
            "semanticPins"
        );
        this.referenceSnapshots = Objects.requireNonNull(
            referenceSnapshots,
            "referenceSnapshots"
        );
        this.profileRuntime = Objects.requireNonNull(
            profileRuntime,
            "profileRuntime"
        );
        this.evaluatorRuntimeProfiles = Objects.requireNonNull(
            evaluatorRuntimeProfiles,
            "evaluatorRuntimeProfiles"
        );
        // Null is retained only by pre-evaluator unit-fixture constructors. Production
        // uses the @Autowired constructor and therefore always has this service.
        this.evaluatorDefaults = evaluatorDefaults;
    }

    /**
     * Compatibility constructor for focused fixtures that already provide a
     * canonical CSV byte stream.
     */
    public PushEvaluationApplicationService(
        PushProjectScopeAuthorizer authorizer,
        PushArtifactStorePort artifactStore,
        PushCsvParserPort csvParser,
        PushRunRepositoryPort repository,
        PushRunAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        ObjectMapper objectMapper,
        Clock clock,
        PushQualityMetricsPort metrics,
        PushQualityTelemetryPort telemetry,
        PushRowSemanticVersionPinProvider semanticPins,
        PushReferenceSnapshotPort referenceSnapshots,
        PushProfileRuntimeSnapshotResolver profileRuntime,
        PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles,
        PushEvaluatorProfileDefaultService evaluatorDefaults
    ) {
        this(
            authorizer, artifactStore, csvParser,
            passThroughUploadNormalizer(), repository, audit,
            auditReceipts, objectMapper, clock, metrics, telemetry,
            semanticPins, referenceSnapshots, profileRuntime,
            evaluatorRuntimeProfiles, evaluatorDefaults
        );
    }

    /**
     * Compatibility constructor for unit fixtures predating evaluator defaults.
     */
    public PushEvaluationApplicationService(
        PushProjectScopeAuthorizer authorizer,
        PushArtifactStorePort artifactStore,
        PushCsvParserPort csvParser,
        PushRunRepositoryPort repository,
        PushQualityAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        ObjectMapper objectMapper,
        Clock clock,
        PushQualityMetricsPort metrics,
        PushQualityTelemetryPort telemetry,
        PushRowSemanticVersionPinProvider semanticPins,
        PushReferenceSnapshotPort referenceSnapshots,
        PushProfileRuntimeSnapshotResolver profileRuntime,
        PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles
    ) {
        this(
            authorizer, artifactStore, csvParser, repository, audit,
            auditReceipts, objectMapper, clock, metrics, telemetry,
            semanticPins, referenceSnapshots, profileRuntime,
            evaluatorRuntimeProfiles, absentEvaluatorDefaults()
        );
    }

    public Mono<Run> upload(
        UUID projectId,
        PushUploadSource source
    ) {
        return upload(projectId, source, Mono.defer(() ->
            authorizer.requireProjectAccess(projectId)
                .map(identity -> firstNonBlank(
                    identity.userId(), identity.username()
                ))
        ));
    }

    /**
     * Internal worker boundary for a durable, server-authorized workflow.
     * No HTTP controller exposes it; callers must persist their own exact
     * project/lineage command before invoking this method.
     */
    public Mono<Run> uploadForTrustedWorker(
        UUID projectId,
        PushUploadSource source,
        String actorId
    ) {
        String actor = trustedWorkerActor(actorId);
        return upload(projectId, source, Mono.just(actor))
            .contextWrite(context -> context.put(
                RequestIdentity.CONTEXT_KEY,
                trustedWorkerIdentity(actor, projectId)
            ));
    }

    private Mono<Run> upload(
        UUID projectId,
        PushUploadSource source,
        Mono<String> owner
    ) {
        return Mono.defer(() -> {
            long startedNanos = System.nanoTime();
            UUID correlationId = UUID.randomUUID();
            UUID runId = UUID.randomUUID();
            AtomicReference<UploadPhase> phase =
                new AtomicReference<>(UploadPhase.FILE_VALIDATION);
            Mono<Run> upload = Mono.fromRunnable(() ->
                    validateTabularFile(source))
                .doOnSuccess(ignored ->
                    phase.set(UploadPhase.AUTHORIZATION))
                .then(owner)
                .flatMap(ownerId -> {
                    phase.set(UploadPhase.NORMALIZATION);
                    return uploadNormalizer.normalize(source)
                        .onErrorResume(error -> auditPreflightFailure(
                            projectId,
                            runId,
                            error
                        ))
                        .flatMap(normalized -> {
                            phase.set(UploadPhase.STORAGE);
                            return artifactStore.storeSource(
                                projectId,
                                runId,
                                normalized.content()
                            );
                        })
                        .doOnNext(ignored ->
                            phase.set(UploadPhase.PREFLIGHT))
                        .flatMap(stored -> artifactStore.readSource(
                                projectId,
                                runId,
                                csvParser::preflight
                            )
                            .onErrorResume(error ->
                                artifactStore.deleteSource(
                                        projectId,
                                        runId
                                    )
                                    .transform(cleanup ->
                                        bestEffortForContractFailure(
                                            cleanup,
                                            error
                                        ))
                                    .then(auditPreflightFailure(
                                        projectId,
                                        runId,
                                        error
                                    )))
                            .flatMap(preflight -> {
                                phase.set(UploadPhase.PERSISTENCE);
                                Instant now = clock.instant();
                                Run draft = new Run(
                                    runId,
                                    projectId,
                                    ownerId,
                                    stored.locator(),
                                    stored.plaintextSha256(),
                                    preflight,
                                    null,
                                    null,
                                    RunStatus.UPLOADED,
                                    0,
                                    preflight.totalRows(),
                                    0,
                                    null,
                                    null,
                                    0,
                                    now,
                                    now,
                                    null,
                                    now,
                                    null,
                                    null,
                                    RunType.INITIAL,
                                    0,
                                    null,
                                    null
                                ).withSourceFilename(source.filename());
                                Mono<Run> insert = repository.insertDraft(
                                    draft,
                                    stored.plaintextBytes()
                                );
                                return insert
                                    .onErrorResume(error ->
                                        reconcileDraftInsertFailure(
                                            draft,
                                            error
                                        ))
                                    // Repository reads intentionally omit raw preview
                                    // rows. Restore only this request's bounded parser
                                    // result for the one-time upload response.
                                    .map(persisted ->
                                        persisted.withPreflight(preflight));
                            }));
                });
            return telemetry.observe(
                    Operation.UPLOAD_PREFLIGHT,
                    DiagnosticContext.upload(
                        correlationId,
                        runId,
                        projectId
                    ),
                    upload
                )
                .doOnNext(ignored -> {
                    metrics.recordUploadPreflight(
                        PushQualityMetricsPort.elapsed(
                            startedNanos
                        ),
                        UploadPreflightStatus.SUCCESS
                    );
                    metrics.recordUploadDraft(
                        UploadDraftStatus.UPLOADED
                    );
                    metrics.recordRunStatus(RunMetricStatus.UPLOADED);
                })
                .doOnError(error -> {
                    metrics.recordUploadPreflight(
                        PushQualityMetricsPort.elapsed(
                            startedNanos
                        ),
                        preflightStatus(phase.get(), error)
                    );
                    metrics.recordUploadDraft(
                        draftStatus(phase.get())
                    );
                });
        });
    }

    public Flux<ProjectOption> listAccessibleProjects() {
        return authorizer.accessibleActiveProjects()
            .map(project -> new ProjectOption(
                project.getId(),
                project.getName()
            ));
    }

    public Flux<EvaluationProfileOption> listPublishedProfiles(
        UUID projectId
    ) {
        return authorizer.requireProjectAccess(projectId)
            .thenMany(repository.listPublishedProfiles(projectId));
    }

    private Mono<Run> reconcileDraftInsertFailure(
        Run attempted,
        Throwable originalFailure
    ) {
        return repository.findById(attempted.id())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(existing -> {
                if (existing.isPresent()) {
                    return exactUploadedDraft(existing.get(), attempted)
                        ? Mono.just(existing.get())
                        : Mono.error(originalFailure);
                }
                return artifactStore.deleteSource(
                        attempted.projectId(),
                        attempted.id()
                    )
                    .onErrorResume(cleanupFailure -> Mono.empty())
                    .then(Mono.error(originalFailure));
            })
            // An inconclusive reconciliation must preserve the encrypted source.
            // PCQG-E1-16 can safely reap an orphan, while eager deletion could
            // corrupt a draft whose COMMIT succeeded but whose acknowledgement
            // was lost.
            .onErrorResume(reconciliationFailure ->
                Mono.error(originalFailure));
    }

    private static boolean exactUploadedDraft(Run persisted, Run attempted) {
        return persisted.id().equals(attempted.id())
            && persisted.projectId().equals(attempted.projectId())
            && persisted.ownerId().equals(attempted.ownerId())
            && Objects.equals(
            persisted.sourceArtifactUri(),
            attempted.sourceArtifactUri()
        )
            && persisted.sourceSha256().equals(attempted.sourceSha256())
            && persisted.preflight().withoutPreview().equals(
            attempted.preflight().withoutPreview()
        )
            && persisted.status() == RunStatus.UPLOADED
            && persisted.version() == 0
            && persisted.totalRows() == attempted.totalRows()
            && persisted.processedRows() == 0
            && persisted.startedAt() == null
            && persisted.profileId() == null
            && persisted.configFingerprint() == null
            && persisted.failureCode() == null;
    }

    public Mono<Run> start(
        UUID runId,
        String ifMatch,
        String idempotencyKey,
        StartRequest request
    ) {
        requireHeader(ifMatch, "If-Match");
        requireHeader(idempotencyKey, "Idempotency-Key");
        Objects.requireNonNull(request, "request");

        return startWithValidatedProfile(
            runId,
            idempotencyKey,
            request,
            (run, startRequest) -> validateStartRequest(
                run, ifMatch, startRequest
            )
        );
    }

    /**
     * Starts a canonical V1 run from only its selected immutable configurable
     * publication. This deliberately does not look up a legacy profile row
     * when forming the run snapshot.
     */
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

    /**
     * Trusted internal admission for an exact immutable publication snapshot.
     * It retains the ordinary project authorization, draft ETag and durable
     * approval path; only default-profile lookup is intentionally bypassed.
     */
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

    /**
     * Worker-only counterpart of {@link #startWithTrustedPublication}. The
     * durable caller owns admission and lineage; this method deliberately
     * avoids request-scoped project authorization while retaining every draft,
     * publication and runtime precondition.
     */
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

    /**
     * The single immutable configurable publication eligible for V1 runs.
     */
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

    private Mono<Run> startWithValidatedProfile(
        UUID runId,
        String idempotencyKey,
        StartRequest request,
        BiFunction<Run, StartRequest, Mono<PublishedProfile>> profileValidator
    ) {

        return repository.findById(runId)
            .switchIfEmpty(Mono.error(new NotFoundException("Evaluation run not found")))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                .map(identity -> new AuthorizedRun(
                    run,
                    firstNonBlank(identity.userId(), identity.username())
                )))
            .flatMap(authorized -> profileValidator.apply(
                    authorized.run(), request
                )
                .flatMap(profile -> semanticPins.capture()
                    .flatMap(pins -> {
                        Run run = authorized.run();
                        Instant startedAt = clock.instant();
                        return profileRuntime.resolve(
                                run.projectId(), profile, pins, startedAt
                            )
                            .flatMap(runtime -> startWithResolvedRuntime(
                                authorized, request, idempotencyKey,
                                profile.id(), profile.version(),
                                profile.configFingerprint(), pins,
                                runtime, startedAt
                            ));
                    })));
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
                    run, firstNonBlank(identity.userId(), identity.username())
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
            .flatMap(run -> startWithValidatedConfigurableProfile(
                    new AuthorizedRun(run, actorId),
                    idempotencyKey,
                    request,
                    publicationValidator
                )
                .contextWrite(context -> context.put(
                    RequestIdentity.CONTEXT_KEY,
                    trustedWorkerIdentity(actorId, run.projectId())
                )));
    }

    private Mono<Run> startWithValidatedConfigurableProfile(
        AuthorizedRun authorized,
        String idempotencyKey,
        StartRequest request,
        BiFunction<Run, StartRequest, Mono<StoredPublication>> publicationValidator
    ) {
        return publicationValidator.apply(authorized.run(), request)
            .flatMap(stored -> semanticPins.capture().flatMap(pins -> {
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

    private Mono<Run> startWithResolvedRuntime(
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
        return referenceSnapshot(run, request, startedAt).flatMap(reference -> {
            Map<String, Object> inputSnapshot = inputSnapshot(
                run, request, profileId, profileVersion, profileFingerprint,
                pins, runtime, reference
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
            return telemetry.observe(
                Operation.EXPLICIT_START,
                DiagnosticContext.run(
                    correlationId, run.id(), run.projectId(), profileVersion, Stage.START
                ),
                repository.start(commit)
            );
        });
    }

    public Mono<Run> status(UUID runId) {
        return repository.findById(runId)
            .switchIfEmpty(Mono.error(new NotFoundException("Evaluation run not found")))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId()).thenReturn(run));
    }

    /**
     * Rebuilds all accepted rows from the encrypted source while an upload is
     * still an available, never-started draft. The result remains bounded by
     * the parser's upload row limit and is not persisted in the run projection.
     */
    public Mono<Preflight> loadDraftPreview(UUID runId) {
        return repository.findById(runId)
            .switchIfEmpty(Mono.error(
                new NotFoundException("Evaluation run not found")
            ))
            .flatMap(run -> authorizer.requireProjectAccess(
                    run.projectId()
                )
                .thenReturn(run))
            .flatMap(run -> {
                if (run.status() != RunStatus.UPLOADED
                    || run.evaluationStarted()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "DRAFT_PREVIEW_UNAVAILABLE"
                    ));
                }
                return repository.findSourceAccess(run.id())
                    .switchIfEmpty(Mono.error(
                        new NotFoundException(
                            "Evaluation run not found"
                        )
                    ))
                    .flatMap(access -> {
                        if (!run.projectId().equals(
                            access.projectId()
                        )) {
                            return Mono.error(new NotFoundException(
                                "Evaluation run not found"
                            ));
                        }
                        if (!access.available()) {
                            return Mono.error(
                                new PushQualityFailure(
                                    FailureKind.GONE,
                                    "SOURCE_EXPIRED"
                                )
                            );
                        }
                        return artifactStore.readSource(
                            access.projectId(),
                            access.runId(),
                            csvParser::draftPreview
                        );
                    });
            });
    }

    public Mono<SourceCsvDownload> downloadSource(
        UUID runId,
        DataBufferFactory buffers
    ) {
        Objects.requireNonNull(buffers, "buffers");
        return repository.findSourceAccess(runId)
            .switchIfEmpty(Mono.error(
                new NotFoundException("Evaluation run not found")
            ))
            .flatMap(access -> authorizer.requireProjectAccess(
                    access.projectId()
                )
                .thenReturn(access))
            .flatMap(access -> {
                if (!access.available()) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.GONE,
                        "SOURCE_EXPIRED"
                    ));
                }
                return Mono.just(new SourceCsvDownload(
                    "push-quality-source-" + access.runId() + ".csv",
                    artifactStore.streamSource(
                        access.projectId(),
                        access.runId(),
                        buffers
                    )
                ));
            });
    }

    public Mono<Run> rescore(
        UUID parentRunId,
        String idempotencyKey
    ) {
        requireHeader(idempotencyKey, "Idempotency-Key");
        String idempotencyKeyHash = hash(
            idempotencyKey.trim().getBytes(StandardCharsets.UTF_8)
        );
        return repository.findById(parentRunId)
            .switchIfEmpty(Mono.error(
                new NotFoundException("Evaluation run not found")
            ))
            .flatMap(run -> authorizer.requireProjectAccess(
                    run.projectId()
                )
                .map(identity -> new AuthorizedRun(
                    run,
                    firstNonBlank(
                        identity.userId(),
                        identity.username()
                    )
                )))
            .flatMap(authorized -> {
                Run parent = authorized.run();
                UUID runId = UUID.randomUUID();
                UUID approvalId = UUID.randomUUID();
                UUID correlationId = UUID.randomUUID();
                Mono<Run> command = repository.findRescoreByIdempotency(
                        parent.projectId(),
                        authorized.actorId(),
                        parent.id(),
                        idempotencyKeyHash
                    )
                    .switchIfEmpty(Mono.defer(() -> {
                        validateRescoreParent(parent);
                        return artifactStore.cloneSource(
                                parent.projectId(),
                                parent.id(),
                                runId
                            )
                            .flatMap(stored -> {
                                if (!parent.sourceSha256().equals(
                                    stored.plaintextSha256()
                                )) {
                                    return cleanupClonedSourceAndFail(
                                        parent.projectId(),
                                        runId,
                                        new IllegalStateException(
                                            "Cloned Push Quality source hash changed"
                                        )
                                    );
                                }
                                RescoreCommit commit = new RescoreCommit(
                                    runId,
                                    parent.id(),
                                    parent.projectId(),
                                    authorized.actorId(),
                                    stored.locator(),
                                    stored.plaintextSha256(),
                                    approvalId,
                                    idempotencyKeyHash,
                                    clock.instant()
                                );
                                return repository.rescore(commit)
                                    .flatMap(persisted ->
                                        persisted.id().equals(runId)
                                            ? Mono.just(persisted)
                                            : cleanupClonedSourceBestEffort(
                                            parent.projectId(),
                                            runId
                                        ).thenReturn(persisted))
                                    .onErrorResume(error ->
                                        reconcileRescoreInsertFailure(
                                            commit,
                                            error
                                        ));
                            });
                    }));
                return telemetry.observe(
                    Operation.LIFECYCLE_COMMAND,
                    DiagnosticContext.run(
                        correlationId,
                        runId,
                        parent.projectId(),
                        parent.profileVersion(),
                        Stage.START
                    ),
                    command
                );
            });
    }

    private static void validateRescoreParent(Run parent) {
        if (parent.startedAt() == null
            || !List.of(
            RunStatus.COMPLETED,
            RunStatus.FAILED,
            RunStatus.CANCELLED
        ).contains(parent.status())) {
            throw new PushQualityFailure(
                FailureKind.CONFLICT,
                "RESCORE_SOURCE_NOT_TERMINAL"
            );
        }
        if (parent.sourceArtifactUri() == null
            || parent.sourceArtifactUri().isBlank()) {
            throw new PushQualityFailure(
                FailureKind.GONE,
                "SOURCE_UNAVAILABLE"
            );
        }
    }

    private Mono<Run> reconcileRescoreInsertFailure(
        RescoreCommit attempted,
        Throwable originalFailure
    ) {
        return repository.findById(attempted.runId())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(existing -> {
                if (existing.isPresent()
                    && exactRescore(
                    existing.get(),
                    attempted
                )) {
                    return Mono.just(existing.get());
                }
                return cleanupClonedSourceAndFail(
                    attempted.projectId(),
                    attempted.runId(),
                    originalFailure
                );
            })
            // An inconclusive reconciliation preserves the encrypted clone.
            // Retention can safely reap an orphan; eager deletion could
            // corrupt a committed rescore whose acknowledgement was lost.
            .onErrorResume(reconciliationFailure -> {
                if (reconciliationFailure != originalFailure) {
                    originalFailure.addSuppressed(
                        reconciliationFailure
                    );
                }
                return Mono.error(originalFailure);
            });
    }

    private static boolean exactRescore(
        Run persisted,
        RescoreCommit attempted
    ) {
        return persisted.id().equals(attempted.runId())
            && persisted.projectId().equals(attempted.projectId())
            && persisted.ownerId().equals(attempted.ownerId())
            && Objects.equals(
            persisted.parentRunId(),
            attempted.parentRunId()
        )
            && persisted.runType() == RunType.FULL_RESCORE
            && Objects.equals(
            persisted.sourceArtifactUri(),
            attempted.sourceArtifactUri()
        )
            && persisted.sourceSha256().equals(
            attempted.sourceSha256()
        )
            && Objects.equals(
            persisted.idempotencyKeyHash(),
            attempted.idempotencyKeyHash()
        );
    }

    private Mono<Void> cleanupClonedSourceBestEffort(
        UUID projectId,
        UUID runId
    ) {
        return artifactStore.deleteSource(projectId, runId)
            .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Run> cleanupClonedSourceAndFail(
        UUID projectId,
        UUID runId,
        Throwable originalFailure
    ) {
        return artifactStore.deleteSource(projectId, runId)
            .onErrorResume(cleanupFailure -> {
                if (cleanupFailure != originalFailure) {
                    originalFailure.addSuppressed(cleanupFailure);
                }
                return Mono.empty();
            })
            .then(Mono.error(originalFailure));
    }

    private Mono<PublishedProfile> validateStartRequest(
        Run run,
        String ifMatch,
        StartRequest request
    ) {
        return validateStartPreconditions(run, ifMatch, request)
            .then(evaluatorRuntimeProfiles.selected(
                    run.projectId(),
                    request.evaluationProfileId()
                )
                .flatMap(ignored -> repository.findPublishedProfile(
                        run.projectId(),
                        request.evaluationProfileId()
                    )
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.UNPROCESSABLE_ENTITY,
                        "EVALUATION_PROFILE_NOT_FOUND"
                    ))))
                .switchIfEmpty(Mono.defer(() -> repository
                    .findPublishedProfile(
                        run.projectId(),
                        request.evaluationProfileId()
                    )))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    FailureKind.UNPROCESSABLE_ENTITY,
                    "EVALUATION_PROFILE_NOT_FOUND"
                )))
                .flatMap(profile -> {
                    if (run.status() == RunStatus.UPLOADED
                        && !profile.published()) {
                        return Mono.error(new PushQualityFailure(
                            FailureKind.UNPROCESSABLE_ENTITY,
                            "EVALUATION_PROFILE_NOT_PUBLISHED"
                        ));
                    }
                    return Mono.just(profile);
                }));
    }

    private Mono<StoredPublication> validateConfigurableStartRequest(
        Run run,
        String ifMatch,
        StartRequest request
    ) {
        return validateStartPreconditions(run, ifMatch, request)
            .then(currentEvaluatorDefault(run.projectId())
                .map(PushEvaluatorProfileDefaultService.DefaultSelection::publication)
                .filter(selected -> request.evaluationProfileId().equals(
                    selected.publication().profileId()
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    FailureKind.UNPROCESSABLE_ENTITY,
                    "CONFIGURABLE_EVALUATOR_PUBLICATION_REQUIRED"
                )))
            );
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

    private static PushEvaluatorProfileDefaultService absentEvaluatorDefaults() {
        return null;
    }

    private static PushUploadNormalizerPort passThroughUploadNormalizer() {
        return Mono::just;
    }

    private Mono<PushEvaluatorProfileDefaultService.DefaultSelection>
    currentEvaluatorDefault(UUID projectId) {
        if (evaluatorDefaults == null) {
            return Mono.error(new IllegalStateException(
                "evaluator default-selection service is unavailable"
            ));
        }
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
        snapshot.put("profileRuntimeCommand", stableProfileRuntime(profileRuntime));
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

    static Map<String, Object> stableProfileRuntime(
        ProfileRuntimeSnapshot runtime
    ) {
        Map<String, Object> stable = new LinkedHashMap<>();
        stable.put("schemaVersion", runtime.schemaVersion());
        stable.put("profileId", runtime.profileId().toString());
        stable.put(
            "profileFamilyId",
            runtime.profileFamilyId().toString()
        );
        stable.put("profileVersion", runtime.profileVersion());
        stable.put(
            "profileSchemaVersion",
            runtime.profileSchemaVersion()
        );
        stable.put(
            "profileConfigFingerprint",
            runtime.profileConfigFingerprint()
        );
        stable.put("requestedAiMode", runtime.requestedAiMode());
        stable.put("effectiveAiMode", runtime.effectiveAiMode());
        if (runtime.scorePolicy() != null) {
            stable.put("scorePolicy", runtime.scorePolicy());
        }
        stable.put(
            "evaluatorPublication",
            runtime.evaluatorPublication()
        );
        return Map.copyOf(stable);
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

    private static void validateTabularFile(PushUploadSource source) {
        if (source == null || source.filename() == null
            || !supportedTabularFilename(source.filename())) {
            throw new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            );
        }
    }

    private static boolean supportedTabularFilename(String filename) {
        String normalized = filename.toLowerCase(java.util.Locale.ROOT);
        return normalized.endsWith(".csv") || normalized.endsWith(".xlsx");
    }

    private static Throwable uploadFailure(Throwable error) {
        if (error instanceof PushCsvContractException contract) {
            return new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                contract.code()
            );
        }
        return error;
    }

    private <T> Mono<T> auditPreflightFailure(
        UUID projectId,
        UUID runId,
        Throwable error
    ) {
        if (!(error instanceof PushCsvContractException contract)) {
            return Mono.error(error);
        }
        Instant occurredAt = clock.instant();
        Mono<Void> canonical = audit.preflightFailed(
            new PushQualityAuditPort.PreflightFailed(
                projectId,
                runId,
                occurredAt,
                contract.code()
            )
        );
        return auditReceipts.transactional(
                PushQualityAuditReceiptBoundary.Event.PREFLIGHT_FAILED,
                runId,
                occurredAt,
                canonical
            )
            .then(Mono.error(uploadFailure(contract)));
    }

    private Mono<Void> bestEffortForContractFailure(
        Mono<Void> cleanup,
        Throwable original
    ) {
        if (!(original instanceof PushCsvContractException)) {
            return cleanup;
        }
        return cleanup.onErrorResume(cleanupError -> {
            if (cleanupError != original) {
                original.addSuppressed(cleanupError);
            }
            return Mono.empty();
        });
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

    private static RequestIdentity trustedWorkerIdentity(
        String actorId,
        UUID projectId
    ) {
        String actor = trustedWorkerActor(actorId);
        return new RequestIdentity(
            actor,
            actor,
            List.of(),
            List.of(),
            List.of(Objects.requireNonNull(projectId, "projectId").toString()),
            List.of(),
            RequestIdentity.TrustLevel.SERVER_INTERNAL
        );
    }

    private static String firstNonBlank(String... values) {
        return java.util.Arrays.stream(values)
            .filter(value -> value != null && !value.isBlank())
            .map(String::trim)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Trusted actor identity is required"));
    }

    private static UploadPreflightStatus preflightStatus(
        UploadPhase phase,
        Throwable error
    ) {
        return switch (phase) {
            case FILE_VALIDATION -> UploadPreflightStatus.CONTRACT_FAILURE;
            case AUTHORIZATION -> UploadPreflightStatus.AUTHORIZATION_FAILURE;
            case NORMALIZATION -> UploadPreflightStatus.CONTRACT_FAILURE;
            case STORAGE -> UploadPreflightStatus.STORAGE_FAILURE;
            case PREFLIGHT -> error instanceof PushCsvContractException
                || error instanceof PushQualityFailure response
                && response.kind()
                == FailureKind.UNPROCESSABLE_ENTITY
                ? UploadPreflightStatus.CONTRACT_FAILURE
                : UploadPreflightStatus.STORAGE_FAILURE;
            case PERSISTENCE -> UploadPreflightStatus.PERSISTENCE_FAILURE;
        };
    }

    private static UploadDraftStatus draftStatus(UploadPhase phase) {
        return switch (phase) {
            case FILE_VALIDATION -> UploadDraftStatus.PREFLIGHT_FAILED;
            case AUTHORIZATION -> UploadDraftStatus.AUTHORIZATION_FAILED;
            case NORMALIZATION -> UploadDraftStatus.PREFLIGHT_FAILED;
            case STORAGE -> UploadDraftStatus.STORE_FAILED;
            case PREFLIGHT -> UploadDraftStatus.PREFLIGHT_FAILED;
            case PERSISTENCE -> UploadDraftStatus.PERSIST_FAILED;
        };
    }

    private enum UploadPhase {
        FILE_VALIDATION,
        AUTHORIZATION,
        NORMALIZATION,
        STORAGE,
        PREFLIGHT,
        PERSISTENCE
    }

    public record ProjectOption(UUID id, String name) {

        public ProjectOption {
            Objects.requireNonNull(id, "id");
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name is required");
            }
            name = name.trim();
        }
    }

    private record AuthorizedRun(Run run, String actorId) {
    }

    public record SourceCsvDownload(
        String filename,
        Flux<DataBuffer> content
    ) {

        public SourceCsvDownload {
            if (filename == null || filename.isBlank()) {
                throw new IllegalArgumentException("filename is required");
            }
            Objects.requireNonNull(content, "content");
        }
    }
}
