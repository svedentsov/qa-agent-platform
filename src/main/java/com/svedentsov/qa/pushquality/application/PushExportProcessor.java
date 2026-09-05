package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.CORRECTED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;

@Service
public final class PushExportProcessor {

    private final ExportRepository repository;
    private final PushExportSnapshotService snapshots;
    private final PushExportReportService reports;
    private final PushExportCsvWriter csvWriter;
    private final PushArtifactStorePort artifacts;
    private final Clock clock;
    private final Duration artifactRetention;

    @Autowired
    public PushExportProcessor(
        ExportRepository repository,
        PushExportSnapshotService snapshots,
        PushExportReportService reports,
        PushExportCsvWriter csvWriter,
        PushArtifactStorePort artifacts,
        @Value("${app.pushquality.export-worker.artifact-retention:PT24H}")
        Duration artifactRetention
    ) {
        this(
            repository,
            snapshots,
            reports,
            csvWriter,
            artifacts,
            Clock.systemUTC(),
            artifactRetention
        );
    }

    PushExportProcessor(
        ExportRepository repository,
        PushExportSnapshotService snapshots,
        PushExportReportService reports,
        PushExportCsvWriter csvWriter,
        PushArtifactStorePort artifacts,
        Clock clock,
        Duration artifactRetention
    ) {
        this.repository = repository;
        this.snapshots = snapshots;
        this.reports = reports;
        this.csvWriter = csvWriter;
        this.artifacts = artifacts;
        this.clock = clock;
        if (artifactRetention == null
            || artifactRetention.isNegative()
            || artifactRetention.isZero()
            || artifactRetention.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException(
                "Export artifact retention must be within (0, 24h]"
            );
        }
        this.artifactRetention = artifactRetention;
    }

    public Mono<Boolean> process(ClaimedExport claimed) {
        ExportJob job = claimed.job();
        if (job.type() != ExportType.CORRECTED_CSV) {
            return Mono.error(new PushExportFailure(
                "EXPORT_TYPE_UNSUPPORTED",
                false,
                "Unsupported durable Push Quality export type"
            ));
        }
        UUID artifactId = claimed.leaseToken();
        Mono<Void> abandonedCleanup = claimed.abandonedArtifactId() == null
            ? Mono.empty()
            : artifacts.deleteExport(
            job.projectId(),
            job.runId(),
            claimed.abandonedArtifactId()
        );
        return abandonedCleanup.then(repository.findCompletedRun(job.runId()))
            .switchIfEmpty(Mono.error(new PushExportFailure(
                "EXPORT_RUN_UNAVAILABLE",
                false,
                "Export source evaluation is no longer completed"
            )))
            .flatMap(context -> {
                if (!context.projectId().equals(job.projectId())) {
                    return Mono.error(new PushExportFailure(
                        "EXPORT_SCOPE_MISMATCH",
                        false,
                        "Export source scope is invalid"
                    ));
                }
                if (!context.sourceAvailable()) {
                    return Mono.error(new PushExportFailure(
                        "SOURCE_EXPIRED",
                        false,
                        "Export source snapshot is unavailable"
                    ));
                }
                return repository.loadSelections(job.id())
                    .flatMap(selections -> snapshots.load(
                        context,
                        selections
                    ));
            })
            .flatMap(snapshot -> writeAndComplete(
                claimed,
                artifactId,
                snapshot
            ));
    }

    public Mono<Integer> expireDue(int limit) {
        if (limit < 1 || limit > 500) {
            return Mono.error(new IllegalArgumentException(
                "Export cleanup limit must be within [1, 500]"
            ));
        }
        Instant now = clock.instant();
        // Durable export artifacts are owned by the shared, DB-leased retention
        // workflow. This bounded scheduler only scavenges crash-left ephemeral
        // preparation spools and therefore cannot race durable metadata.
        return artifacts.deleteExpiredEphemeralExports(
            now.minus(artifactRetention),
            limit
        );
    }

    private Mono<Boolean> writeAndComplete(
        ClaimedExport claimed,
        UUID artifactId,
        ExportSnapshot snapshot
    ) {
        if (!snapshot.selectionFingerprint().equals(
            claimed.job().selectionFingerprint()
        )) {
            return Mono.error(new IllegalStateException(
                "Export selection snapshot changed"
            ));
        }
        Map<String, Object> metadataBuilder = new LinkedHashMap<>();
        metadataBuilder.put("manifestSchemaVersion", MANIFEST_SCHEMA_VERSION);
        metadataBuilder.put("csvSchemaVersion", CORRECTED_CSV_SCHEMA_VERSION);
        metadataBuilder.put("formulaEscapeVersion", FORMULA_ESCAPE_VERSION);
        metadataBuilder.put("exportType", ExportType.CORRECTED_CSV.name());
        metadataBuilder.put("runId", snapshot.context().runId().toString());
        metadataBuilder.put("sourceSha256", snapshot.context().sourceSha256());
        metadataBuilder.put(
            "decisionVersion",
            snapshot.context().decisionVersion()
        );
        metadataBuilder.put(
            "selectionFingerprint",
            snapshot.selectionFingerprint()
        );
        metadataBuilder.put("snapshotIdentity", "CURRENT_RUN_PROJECTION");
        metadataBuilder.put("filterIdentity", "ALL_ROWS");
        if (snapshot.context().decisionPolicyVersion() != null) {
            metadataBuilder.put(
                "decisionPolicyVersion",
                snapshot.context().decisionPolicyVersion()
            );
            metadataBuilder.put(
                "decisionPolicyDigest",
                snapshot.context().decisionPolicyDigest()
            );
            metadataBuilder.put(
                "decisionPolicySnapshotVersion",
                snapshot.context().decisionPolicySnapshotVersion()
            );
            if (snapshot.context().batchDecisionPolicyOutcome() != null) {
                metadataBuilder.put(
                    "batchDecisionPolicyOutcome",
                    snapshot.context().batchDecisionPolicyOutcome()
                );
            }
        }
        Map<String, Object> metadata = Map.copyOf(metadataBuilder);
        return reports.fingerprint(ExportType.CORRECTED_CSV, snapshot)
            .flatMap(fingerprint -> artifacts.writeExportReactive(
                    snapshot.context().projectId(),
                    snapshot.context().runId(),
                    artifactId,
                    output -> csvWriter.writeCorrected(snapshot, output)
                )
                .onErrorResume(error -> artifacts.deleteExport(
                        snapshot.context().projectId(),
                        snapshot.context().runId(),
                        artifactId
                    )
                    .onErrorResume(ignored -> Mono.empty())
                    .then(Mono.error(error)))
                .flatMap(artifact -> {
                    Instant completedAt = clock.instant();
                    return repository.complete(
                            claimed,
                            artifact,
                            fingerprint,
                            snapshot.context().totalRows(),
                            metadata,
                            completedAt,
                            completedAt.plus(artifactRetention)
                        )
                        .onErrorResume(error -> reconcileUncertainCompletion(
                            claimed,
                            artifact,
                            artifactId,
                            error
                        ))
                        .flatMap(completed -> completed
                            ? Mono.just(true)
                            : artifacts.deleteExport(
                                snapshot.context().projectId(),
                                snapshot.context().runId(),
                                artifactId
                            )
                            .thenReturn(false));
                }));
    }

    private Mono<Boolean> reconcileUncertainCompletion(
        ClaimedExport claimed,
        com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact artifact,
        UUID artifactId,
        Throwable completionError
    ) {
        return repository.findById(claimed.job().id())
            .flatMap(current -> {
                if (current.status()
                    == com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus.COMPLETED
                    && artifact.locator().equals(
                    current.artifactLocator()
                )) {
                    return Mono.just(true);
                }
                return artifacts.deleteExport(
                        claimed.job().projectId(),
                        claimed.job().runId(),
                        artifactId
                    )
                    .onErrorResume(ignored -> Mono.empty())
                    .then(Mono.error(completionError));
            })
            .switchIfEmpty(Mono.error(completionError))
            .onErrorResume(reconciliationError -> {
                if (reconciliationError == completionError) {
                    return Mono.error(completionError);
                }
                completionError.addSuppressed(reconciliationError);
                return Mono.error(completionError);
            });
    }

    static UUID artifactId(ExportJob job) {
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
}
