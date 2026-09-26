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
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort.ReplaceDraftSource;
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
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

@Service
public final class PushEvaluationUploadService {

    private final PushProjectScopeAuthorizer authorizer;
    private final PushExecutionIdentityPort executionIdentities;
    private final PushArtifactStorePort artifactStore;
    private final PushCsvParserPort csvParser;
    private final PushUploadNormalizerPort uploadNormalizer;
    private final PushRunRepositoryPort repository;
    private final PushRunAuditPort audit;
    private final PushQualityAuditReceiptBoundary auditReceipts;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushQualityTelemetryPort telemetry;

    @Autowired
    public PushEvaluationUploadService(
        PushProjectScopeAuthorizer authorizer,
        PushExecutionIdentityPort executionIdentities,
        PushArtifactStorePort artifactStore,
        PushCsvParserPort csvParser,
        PushUploadNormalizerPort uploadNormalizer,
        PushRunRepositoryPort repository,
        PushRunAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        Clock clock,
        PushQualityMetricsPort metrics,
        PushQualityTelemetryPort telemetry
    ) {
        this.authorizer = authorizer;
        this.executionIdentities = Objects.requireNonNull(executionIdentities, "executionIdentities");
        this.artifactStore = artifactStore;
        this.csvParser = csvParser;
        this.uploadNormalizer = Objects.requireNonNull(uploadNormalizer, "uploadNormalizer");
        this.repository = repository;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.clock = clock;
        this.metrics = metrics;
        this.telemetry = telemetry;
    }

    public Mono<Run> upload(
        UUID projectId,
        PushUploadSource source
    ) {
        return upload(projectId, source, Mono.defer(() ->
            authorizer.requireProjectAccess(projectId)
                .map(PushActor::userId)
        ));
    }

    public Mono<Run> uploadForTrustedWorker(
        UUID projectId,
        PushUploadSource source,
        String actorId
    ) {
        String actor = trustedWorkerActor(actorId);
        return executionIdentities.underServerInternalActor(
            actor,
            projectId,
            upload(projectId, source, Mono.just(actor))
        );
    }

    public Mono<Run> uploadExactForTrustedWorker(UUID projectId, UUID runId, byte[] csv, String actorId) {
        String actor = trustedWorkerActor(actorId);
        byte[] snapshot = csv.clone();
        String sourceHash = hash(snapshot);
        Mono<Run> exactUpload = repository.findById(runId).flatMap(existing -> {
            if (!existing.projectId().equals(projectId) || !existing.ownerId().equals(actor)
                || !existing.sourceSha256().equals(sourceHash)) {
                return Mono.error(new PushQualityFailure(FailureKind.CONFLICT, "PUSH_DATASET_SOURCE_IDENTITY_CONFLICT"));
            }
            return Mono.just(existing);
        }).switchIfEmpty(Mono.defer(() -> artifactStore.storeExactSource(projectId, runId, snapshot)
            .flatMap(stored -> {
                Preflight preflight = csvParser.preflight(new java.io.ByteArrayInputStream(snapshot));
                Instant now = clock.instant();
                Run draft = new Run(runId, projectId, actor, stored.locator(), stored.plaintextSha256(),
                    preflight, null, null, RunStatus.UPLOADED, 0, preflight.totalRows(), 0,
                    null, null, 0, now, now, null, now, null, null, null, null,
                    RunType.INITIAL, 0, null, null, "dataset-run-" + runId + ".csv");
                // Never compensate an uncertain DB result by deleting the sealed source.
                return repository.insertDraft(draft, stored.plaintextBytes());
            })));
        return executionIdentities.underServerInternalActor(
            actor,
            projectId,
            exactUpload
        );
    }

    public Mono<Run> replaceSource(
        UUID runId,
        String ifMatch,
        PushUploadSource source
    ) {
        return Mono.defer(() -> {
            requireHeader(ifMatch, "If-Match");
            validateTabularFile(source);
            return repository.findById(runId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                    "Evaluation run not found"
                )))
                .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                    .flatMap(actor -> {
                        if (!run.ownerId().equals(actor.userId())) {
                            return Mono.error(new NotFoundException(
                                "Evaluation run not found"
                            ));
                        }
                        if (run.status() == RunStatus.CANCELLED
                            && run.startedAt() == null
                            && "DRAFT_EXPIRED".equals(run.failureCode())) {
                            return Mono.error(new PushQualityFailure(
                                FailureKind.GONE,
                                "DRAFT_EXPIRED"
                            ));
                        }
                        if (run.status() != RunStatus.UPLOADED
                            || run.evaluationStarted()) {
                            return Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "EVALUATION_ALREADY_STARTED"
                            ));
                        }
                        if (!run.etag().equals(ifMatch.trim())) {
                            return Mono.error(new PushQualityFailure(
                                FailureKind.PRECONDITION_FAILED,
                                "DRAFT_VERSION_MISMATCH"
                            ));
                        }
                        return repository.findSourceAccess(run.id())
                            .switchIfEmpty(Mono.error(new NotFoundException(
                                "Evaluation run not found"
                            )))
                            .flatMap(access -> {
                                if (!run.projectId().equals(access.projectId())) {
                                    return Mono.error(new NotFoundException(
                                        "Evaluation run not found"
                                    ));
                                }
                                if (!access.available()) {
                                    return Mono.error(new PushQualityFailure(
                                        FailureKind.GONE,
                                        "SOURCE_UNAVAILABLE"
                                    ));
                                }
                                return uploadNormalizer.normalize(source)
                                    .onErrorMap(PushEvaluationUploadService::uploadFailure)
                                    .flatMap(this::normalizedBytes)
                                    .flatMap(bytes -> Mono.fromCallable(() ->
                                            csvParser.preflight(
                                                new ByteArrayInputStream(bytes)
                                            )
                                        )
                                        .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic())
                                        .onErrorMap(PushEvaluationUploadService::uploadFailure)
                                        .flatMap(preflight -> repository.replaceDraftSource(
                                            new ReplaceDraftSource(
                                                run.id(),
                                                run.projectId(),
                                                actor.userId(),
                                                run.version(),
                                                hash(bytes),
                                                bytes,
                                                preflight,
                                                source.filename()
                                            )
                                        ).map(updated -> updated.withPreflight(preflight))));
                            });
                    }));
        });
    }

    private Mono<byte[]> normalizedBytes(PushUploadSource normalized) {
        return DataBufferUtils.join(
                Flux.from(normalized.content()),
                Math.toIntExact(PushQualityAuditPort.MAX_SOURCE_BYTES)
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            )))
            .map(buffer -> {
                try {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    if (bytes.length == 0) {
                        throw new PushQualityFailure(
                            FailureKind.UNPROCESSABLE_ENTITY,
                            "CSV_FILE_REQUIRED"
                        );
                    }
                    return bytes;
                } finally {
                    DataBufferUtils.release(buffer);
                }
            })
            .onErrorMap(DataBufferLimitException.class, ignored ->
                new PayloadTooLargeException(PushQualityAuditPort.MAX_SOURCE_BYTES)
            );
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
                                    null,
                                    null,
                                    RunType.INITIAL,
                                    0,
                                    null,
                                    null,
                                    source.filename()
                                );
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
                project.id(),
                project.name()
            ));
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
            // An inconclusive reconciliation must preserve the PostgreSQL source.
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

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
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
