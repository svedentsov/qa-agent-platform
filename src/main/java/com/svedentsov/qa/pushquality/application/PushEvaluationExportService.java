package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.audit.PushExportAuditPort;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportSourceUnavailableException;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportTokenCodec;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.ExportScope;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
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
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationKind.CORRECTED_EXPORT_CREATE;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .identity;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.ANNOTATED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;

@Service
public final class PushEvaluationExportService {

    private static final String EXPORT_NOT_FOUND = "Push Quality export not found";

    private final ExportRepository repository;
    private final PushExportSnapshotService snapshots;
    private final PushExportReportService reports;
    private final PushExportCsvWriter csvWriter;
    private final PushExportStructuredWriter structuredWriter;
    private final PushArtifactStorePort artifacts;
    private final ExportTokenCodec tokens;
    private final PushProjectScopeAuthorizer authorizer;
    private final PushExportAuditPort audit;
    private final PushQualityAuditReceiptBoundary auditReceipts;
    private final Clock clock;

    @Autowired
    public PushEvaluationExportService(
            ExportRepository repository,
            PushExportSnapshotService snapshots,
            PushExportReportService reports,
            PushExportCsvWriter csvWriter,
            PushExportStructuredWriter structuredWriter,
            PushArtifactStorePort artifacts,
            ExportTokenCodec tokens,
            PushProjectScopeAuthorizer authorizer,
            PushQualityAuditPort audit,
            PushQualityAuditReceiptBoundary auditReceipts
    ) {
        this(
                repository,
                snapshots,
                reports,
                csvWriter,
                structuredWriter,
                artifacts,
                tokens,
                authorizer,
                audit,
                auditReceipts,
                Clock.systemUTC()
        );
    }

    PushEvaluationExportService(
            ExportRepository repository,
            PushExportSnapshotService snapshots,
            PushExportReportService reports,
            PushExportCsvWriter csvWriter,
            PushExportStructuredWriter structuredWriter,
            PushArtifactStorePort artifacts,
            ExportTokenCodec tokens,
            PushProjectScopeAuthorizer authorizer,
            PushQualityAuditPort audit,
            PushQualityAuditReceiptBoundary auditReceipts,
            Clock clock
    ) {
        this.repository = repository;
        this.snapshots = snapshots;
        this.reports = reports;
        this.csvWriter = csvWriter;
        this.structuredWriter = structuredWriter;
        this.artifacts = artifacts;
        this.tokens = tokens;
        this.authorizer = authorizer;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.clock = clock;
    }

    public Mono<GeneratedExport> annotated(
            UUID runId,
            DataBufferFactory buffers
    ) {
        return annotated(runId, null, buffers);
    }

    public Mono<GeneratedExport> annotated(
            UUID runId,
            SnapshotSelection rowSelection,
            DataBufferFactory buffers
    ) {
        return completedRun(runId)
                .flatMap(context -> authorizer.requireProjectAccess(
                                context.projectId()
                        )
                        .then(sourceAvailable(context.sourceAvailable()))
                        .then(rowSelection == null
                                ? snapshots.load(context, List.of())
                                : snapshots.load(
                                        context,
                                        List.of(),
                                        rowSelection
                                )))
                .flatMap(snapshot -> reports.fingerprint(
                                ExportType.ANNOTATED_CSV,
                                snapshot
                        )
                        .flatMap(fingerprint -> prepareAnnotated(
                                snapshot,
                                fingerprint,
                                buffers
                        )))
                .onErrorMap(
                        PushExportSnapshotChangedException.class,
                        error -> new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "Push Quality export snapshot changed; retry",
                                error
                        )
                );
    }

    public Mono<GeneratedExport> structuredJson(
            UUID runId,
            SnapshotSelection rowSelection,
            DataBufferFactory buffers
    ) {
        return generated(
                runId,
                rowSelection,
                buffers,
                ExportType.STRUCTURED_JSON
        );
    }

    public Mono<GeneratedExport> humanSummary(
            UUID runId,
            SnapshotSelection rowSelection,
            DataBufferFactory buffers
    ) {
        return generated(
                runId,
                rowSelection,
                buffers,
                ExportType.SUMMARY_TEXT
        );
    }

    private Mono<GeneratedExport> generated(
            UUID runId,
            SnapshotSelection rowSelection,
            DataBufferFactory buffers,
            ExportType type
    ) {
        return completedRun(runId)
                .flatMap(context -> authorizer.requireProjectAccess(
                                context.projectId()
                        )
                        .then(sourceAvailable(context.sourceAvailable()))
                        .then(rowSelection == null
                                ? snapshots.load(context, List.of())
                                : snapshots.load(
                                        context,
                                        List.of(),
                                        rowSelection
                                )))
                .flatMap(snapshot -> reports.fingerprint(type, snapshot)
                        .flatMap(fingerprint -> prepareGenerated(
                                snapshot,
                                fingerprint,
                                buffers,
                                type
                        )))
                .onErrorMap(
                        PushExportSnapshotChangedException.class,
                        error -> new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "Push Quality export snapshot changed; retry",
                                error
                        )
                );
    }

    public Mono<CreatedExport> createCorrected(
            UUID runId,
            String idempotencyKey,
            List<ExportSelection> selections
    ) {
        String normalizedKey = requiredIdempotencyKey(idempotencyKey);
        List<ExportSelection> requested = requireSelections(selections);
        String idempotencyHash = sha256(normalizedKey);
        return completedRun(runId)
                .flatMap(context -> authorizer.requireProjectAccess(
                                context.projectId()
                        )
                        .flatMap(identity -> {
                            return sourceAvailable(context.sourceAvailable())
                                    .then(Mono.defer(() -> {
                                        String requester = requester(identity);
                                        String rawToken = tokens.token(
                                                context.projectId(),
                                                requester,
                                                idempotencyHash
                                        );
                                        String selectionFingerprint =
                                                PushReportFingerprint
                                                        .selectionFingerprint(
                                                                context.projectId(),
                                                                context.runId(),
                                                                requested
                                                        );
                                        OperationIdentity operation = identity(
                                                CORRECTED_EXPORT_CREATE,
                                                new ExportScope(
                                                        context.projectId(),
                                                        context.runId(),
                                                        requester
                                                ),
                                                normalizedKey,
                                                idempotencyHash,
                                                selectionFingerprint
                                        );
                                        String tokenHash = tokens.hash(rawToken);
                                        return repository.findByIdempotency(
                                                        context.projectId(),
                                                        requester,
                                                        idempotencyHash
                                                )
                                                .flatMap(existing -> replay(
                                                        existing,
                                                        context.runId(),
                                                        selectionFingerprint,
                                                        tokenHash,
                                                        rawToken
                                                ))
                                                .switchIfEmpty(Mono.defer(() ->
                                                        repository
                                                                .validateCorrectedSelections(
                                                                        context,
                                                                        requested
                                                                )
                                                                .flatMap(validated -> {
                                                                    ExportJob draft =
                                                                            draft(
                                                                                    context,
                                                                                    requester,
                                                                                    selectionFingerprint,
                                                                                    tokenHash,
                                                                                    idempotencyHash
                                                                            );
                                                                    Mono<ExportJob> created =
                                                                            operation.generation() == 0L
                                                                                    ? repository.createOrReplay(
                                                                                            draft,
                                                                                            validated
                                                                                    )
                                                                                    : repository.createOrReplay(
                                                                                            draft,
                                                                                            validated,
                                                                                            operation.generation()
                                                                                    );
                                                                    return created
                                                                            .map(job ->
                                                                                    new CreatedExport(
                                                                                            job,
                                                                                            rawToken
                                                                                    ));
                                                                })));
                                    }));
                        }))
                .onErrorMap(
                        IllegalArgumentException.class,
                        this::exportRequestError
                )
                .onErrorMap(
                        ExportSourceUnavailableException.class,
                        ignored -> sourceUnavailable()
                );
    }

    private Mono<CreatedExport> replay(
            ExportJob existing,
            UUID runId,
            String selectionFingerprint,
            String tokenHash,
            String rawToken
    ) {
        if (!existing.runId().equals(runId)
                || existing.type() != ExportType.CORRECTED_CSV
                || !existing.selectionFingerprint().equals(
                selectionFingerprint
        )
                || !existing.downloadTokenHash().equals(tokenHash)) {
            return Mono.error(new IllegalArgumentException(
                    "Idempotency-Key was reused with another export request"
            ));
        }
        return Mono.just(new CreatedExport(existing, rawToken));
    }

    private ExportJob draft(
            com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext context,
            String requester,
            String selectionFingerprint,
            String tokenHash,
            String idempotencyHash
    ) {
        return new ExportJob(
                UUID.randomUUID(),
                context.projectId(),
                context.runId(),
                requester,
                ExportType.CORRECTED_CSV,
                ExportStatus.QUEUED,
                selectionFingerprint,
                null,
                null,
                null,
                0,
                0,
                tokenHash,
                idempotencyHash,
                null,
                java.util.Map.of(),
                0,
                null,
                null,
                null,
                clock.instant(),
                null,
                null
        );
    }

    public Mono<ExportJob> status(UUID runId, UUID exportId) {
        return scopedJob(runId, exportId);
    }

    public Mono<DownloadExport> download(
            UUID runId,
            UUID exportId,
            String rawToken,
            DataBufferFactory buffers
    ) {
        return scopedJob(runId, exportId)
                .flatMap(job -> {
                    if (job.status() == ExportStatus.EXPIRED) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.GONE,
                                "Push Quality export expired"
                        ));
                    }
                    if (job.status() != ExportStatus.COMPLETED) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.CONFLICT,
                                "Push Quality export is not ready"
                        ));
                    }
                    if (!tokenMatches(job, rawToken)) {
                        return notFound();
                    }
                    UUID artifactId = artifactId(job);
                    return Mono.just(new DownloadExport(
                            job,
                            "push-quality-" + runId + "-corrected.csv",
                            artifacts.streamExport(
                                    job.projectId(),
                                    job.runId(),
                                    artifactId,
                                    buffers
                            )
                    ));
                });
    }

    private Mono<ExportJob> scopedJob(UUID runId, UUID exportId) {
        return repository.findById(exportId)
                .switchIfEmpty(notFound())
                .flatMap(job -> {
                    if (!job.runId().equals(runId)) {
                        return notFound();
                    }
                    return authorizer.requireProjectAccess(job.projectId())
                            .thenReturn(job);
                });
    }

    private Mono<com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext>
    completedRun(UUID runId) {
        return repository.findCompletedRun(runId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Completed Push Quality evaluation not found"
                )));
    }

    private Mono<GeneratedExport> prepareAnnotated(
            ExportSnapshot snapshot,
            String fingerprint,
            DataBufferFactory buffers
    ) {
        return prepareGenerated(
                snapshot,
                fingerprint,
                buffers,
                ExportType.ANNOTATED_CSV
        );
    }

    private Mono<GeneratedExport> prepareGenerated(
            ExportSnapshot snapshot,
            String fingerprint,
            DataBufferFactory buffers,
            ExportType type
    ) {
        UUID artifactId = UUID.randomUUID();
        UUID projectId = snapshot.context().projectId();
        UUID runId = snapshot.context().runId();
        Mono<com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact>
                preparation = artifacts.writeEphemeralExportReactive(
                        projectId,
                        runId,
                        artifactId,
                        output -> switch (type) {
                            case ANNOTATED_CSV -> csvWriter.writeAnnotated(
                                    snapshot,
                                    output
                            );
                            case STRUCTURED_JSON -> structuredWriter
                                    .writeStructuredJson(
                                            snapshot,
                                            fingerprint,
                                            output
                                    );
                            case SUMMARY_TEXT ->
                                    structuredWriter.writeHumanSummary(
                                            snapshot,
                                            fingerprint,
                                            output
                                    );
                            case CORRECTED_CSV -> Mono.error(
                                    new IllegalArgumentException(
                                            "Corrected CSV uses its "
                                                    + "durable export job"
                                    )
                            );
                        }
                )
                .cache();
        return Mono.usingWhen(
                Mono.just(artifactId),
                ignored -> preparation.flatMap(artifact ->
                        repository.findCompletedRun(runId)
                                .switchIfEmpty(Mono.error(
                                        new ExportSourceUnavailableException()
                                ))
                                .flatMap(current -> {
                                    if (!current.sourceAvailable()) {
                                        return Mono.error(
                                                new ExportSourceUnavailableException()
                                        );
                                    }
                                    boolean same =
                                            snapshot.rowSelection() == null
                                                    ? PushExportSnapshotService
                                                            .sameSnapshot(
                                                                    snapshot
                                                                            .context(),
                                                                    current
                                                            )
                                                    : PushExportSnapshotService
                                                            .sameSourceSnapshot(
                                                                    snapshot
                                                                            .context(),
                                                                    current
                                                            );
                                    if (!same) {
                                        return Mono.error(
                                                new PushExportSnapshotChangedException()
                                        );
                                    }
                                    return repository.databaseTime();
                                })
                ).flatMap(occurredAt -> {
                    Mono<Void> canonical = audit.exportCompleted(
                            new PushQualityAuditPort.ExportCompleted(
                                    projectId,
                                    runId,
                                    artifactId,
                                    occurredAt,
                                    new PushQualityAuditPort.HumanRequest(),
                                    type,
                                    fingerprint,
                                    snapshot.selectedRowCount(),
                                    MANIFEST_SCHEMA_VERSION,
                                    schemaVersion(type),
                                    formulaEscapeVersion(type)
                            )
                    );
                    return auditReceipts.transactional(
                                    PushQualityAuditReceiptBoundary.Event
                                            .EXPORT_COMPLETED,
                                    artifactId,
                                    occurredAt,
                                    canonical
                            )
                                .thenReturn(new GeneratedExport(
                                        fingerprint,
                                        schemaVersion(type),
                                        formulaEscapeVersion(type),
                                        filename(runId, type),
                                        preparedArtifactStream(
                                                projectId,
                                                runId,
                                                artifactId,
                                                buffers
                                        )
                                ));
                }).onErrorMap(
                        ExportSourceUnavailableException.class,
                        sourceError -> sourceUnavailable()
                ),
                ignored -> Mono.empty(),
                (ignored, error) -> deletePreparedArtifact(
                        projectId,
                        runId,
                        artifactId,
                        error
                ),
                ignored -> preparation
                        .onErrorResume(error -> Mono.empty())
                        .then(artifacts.deleteEphemeralExport(
                                projectId,
                                runId,
                                artifactId
                        ))
        );
    }

    private static String schemaVersion(ExportType type) {
        return switch (type) {
            case ANNOTATED_CSV -> ANNOTATED_CSV_SCHEMA_VERSION;
            case STRUCTURED_JSON ->
                    com.svedentsov.qa.pushquality.domain
                            .PushExportContracts
                            .STRUCTURED_JSON_SCHEMA_VERSION;
            case SUMMARY_TEXT ->
                    com.svedentsov.qa.pushquality.domain
                            .PushExportContracts
                            .SUMMARY_TEXT_SCHEMA_VERSION;
            case CORRECTED_CSV ->
                    com.svedentsov.qa.pushquality.domain
                            .PushExportContracts
                            .CORRECTED_CSV_SCHEMA_VERSION;
        };
    }

    private static String formulaEscapeVersion(ExportType type) {
        return type == ExportType.ANNOTATED_CSV
                || type == ExportType.CORRECTED_CSV
                ? FORMULA_ESCAPE_VERSION
                : com.svedentsov.qa.pushquality.domain
                        .PushExportContracts
                        .NO_FORMULA_ESCAPE_VERSION;
    }

    private static String filename(UUID runId, ExportType type) {
        return switch (type) {
            case ANNOTATED_CSV ->
                    "push-quality-" + runId + "-annotated.csv";
            case STRUCTURED_JSON ->
                    "push-quality-" + runId + "-remediations.json";
            case SUMMARY_TEXT ->
                    "push-quality-" + runId + "-summary.txt";
            case CORRECTED_CSV ->
                    "push-quality-" + runId + "-corrected.csv";
        };
    }

    private Mono<Void> deletePreparedArtifact(
            UUID projectId,
            UUID runId,
            UUID artifactId,
            Throwable originalError
    ) {
        return artifacts.deleteEphemeralExport(projectId, runId, artifactId)
                .onErrorResume(cleanupError -> {
                    originalError.addSuppressed(cleanupError);
                    return Mono.empty();
                });
    }

    private Flux<DataBuffer> preparedArtifactStream(
            UUID projectId,
            UUID runId,
            UUID artifactId,
            DataBufferFactory buffers
    ) {
        return Flux.usingWhen(
                Mono.just(artifactId),
                ignored -> artifacts.streamEphemeralExport(
                        projectId,
                        runId,
                        artifactId,
                        buffers
                ),
                ignored -> artifacts.deleteEphemeralExport(
                        projectId,
                        runId,
                        artifactId
                ),
                (ignored, error) -> artifacts.deleteEphemeralExport(
                                projectId,
                                runId,
                                artifactId
                        )
                        .onErrorResume(cleanupError -> {
                            error.addSuppressed(cleanupError);
                            return Mono.empty();
                        }),
                ignored -> artifacts.deleteEphemeralExport(
                        projectId,
                        runId,
                        artifactId
                )
        );
    }

    private boolean tokenMatches(ExportJob job, String rawToken) {
        try {
            return MessageDigest.isEqual(
                    job.downloadTokenHash().getBytes(StandardCharsets.US_ASCII),
                    tokens.hash(rawToken).getBytes(StandardCharsets.US_ASCII)
            );
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static UUID artifactId(ExportJob job) {
        String prefix = "pushquality://projects/" + job.projectId()
                + "/runs/" + job.runId() + "/exports/";
        if (job.artifactLocator() == null
                || !job.artifactLocator().startsWith(prefix)) {
            throw new IllegalStateException(
                    "Stored Push Quality export locator is invalid"
            );
        }
        try {
            return UUID.fromString(job.artifactLocator().substring(
                    prefix.length()
            ));
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                    "Stored Push Quality export locator is invalid",
                    exception
            );
        }
    }

    private static Mono<Void> sourceAvailable(boolean available) {
        return available
                ? Mono.empty()
                : Mono.error(sourceUnavailable());
    }

    private static PushQualityFailure sourceUnavailable() {
        return new PushQualityFailure(
                FailureKind.GONE,
                "Push Quality source artifact is unavailable"
        );
    }

    private static List<ExportSelection> requireSelections(
            List<ExportSelection> selections
    ) {
        if (selections == null || selections.isEmpty()) {
            throw new PushQualityFailure(
                    FailureKind.UNPROCESSABLE_ENTITY,
                    "At least one explicit corrected row selection is required"
            );
        }
        return List.copyOf(selections);
    }

    private static String requiredIdempotencyKey(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 200) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "Idempotency-Key must contain 1..200 characters"
            );
        }
        return value.trim();
    }

    private static String requester(RequestIdentity identity) {
        String value = identity.userId() == null
                ? identity.username()
                : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.UNAUTHORIZED,
                    "Trusted requester identity is required"
            );
        }
        return value;
    }

    private PushQualityFailure exportRequestError(
            IllegalArgumentException error
    ) {
        FailureKind status = error.getMessage() != null
                && error.getMessage().startsWith("Idempotency-Key")
                ? FailureKind.CONFLICT
                : FailureKind.UNPROCESSABLE_ENTITY;
        return new PushQualityFailure(status, error.getMessage(), error);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new NotFoundException(EXPORT_NOT_FOUND));
    }

    public record GeneratedExport(
            String reportFingerprint,
            String csvSchemaVersion,
            String formulaEscapeVersion,
            String filename,
            Flux<DataBuffer> content
    ) {
    }

    public record CreatedExport(ExportJob job, String downloadToken) {
    }

    public record DownloadExport(
            ExportJob job,
            String filename,
            Flux<DataBuffer> content
    ) {
    }

}
