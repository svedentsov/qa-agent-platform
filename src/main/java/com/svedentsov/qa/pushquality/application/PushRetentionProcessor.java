package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactCleanupPage;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactRunCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.DatabaseCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactKind;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseCoordinate;
import com.svedentsov.qa.pushquality.application.PushRetentionPort.OrphanScanClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactDeleteClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .RetentionCleanupTarget;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ResourceCoordinates;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.SyncResult;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .AbandonedReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates DB-first logical expiry with idempotent physical deletion.
 *
 * <p>The database owns due-time and fencing decisions. Filesystem discovery
 * never grants deletion authority by itself.</p>
 */
@Service
public final class PushRetentionProcessor {

    static final String RETENTION_ACTOR = "system:push-retention";
    private static final Duration ORPHAN_SCAN_LEASE = Duration.ofMinutes(5);

    private final PushRetentionPort retention;
    private final PushEvaluationCommandPort commands;
    private final PushArtifactStorePort artifacts;
    private final PushSemanticArtifactLifecyclePort semanticLifecycle;
    private final PushSemanticPrivateArtifactPort semanticArtifacts;
    private final Clock clock;
    private final PushQualityMetricsPort metrics;
    private final PushQualityTelemetryPort telemetry;

    @Autowired
    public PushRetentionProcessor(
            PushRetentionPort retention,
            PushEvaluationCommandPort commands,
            PushArtifactStorePort artifacts,
            PushSemanticArtifactLifecyclePort semanticLifecycle,
            PushSemanticPrivateArtifactPort semanticArtifacts,
            PushQualityMetricsPort metrics,
            PushQualityTelemetryPort telemetry
    ) {
        this(
                retention,
                commands,
                artifacts,
                semanticLifecycle,
                semanticArtifacts,
                Clock.systemUTC(),
                metrics,
                telemetry
        );
    }

    public PushRetentionProcessor(
            PushRetentionPort retention,
            PushEvaluationCommandPort commands,
            PushArtifactStorePort artifacts,
            PushSemanticArtifactLifecyclePort semanticLifecycle,
            PushSemanticPrivateArtifactPort semanticArtifacts
    ) {
        this(
                retention,
                commands,
                artifacts,
                semanticLifecycle,
                semanticArtifacts,
                Clock.systemUTC(),
                PushQualityMetricsPort.noop(),
                PushQualityTelemetryPort.noop()
        );
    }

    PushRetentionProcessor(
            PushRetentionPort retention,
            PushEvaluationCommandPort commands,
            PushArtifactStorePort artifacts,
            PushSemanticArtifactLifecyclePort semanticLifecycle,
            PushSemanticPrivateArtifactPort semanticArtifacts,
            Clock clock
    ) {
        this(
                retention,
                commands,
                artifacts,
                semanticLifecycle,
                semanticArtifacts,
                clock,
                PushQualityMetricsPort.noop(),
                PushQualityTelemetryPort.noop()
        );
    }

    PushRetentionProcessor(
            PushRetentionPort retention,
            PushEvaluationCommandPort commands,
            PushArtifactStorePort artifacts,
            PushSemanticArtifactLifecyclePort semanticLifecycle,
            PushSemanticPrivateArtifactPort semanticArtifacts,
            Clock clock,
            PushQualityMetricsPort metrics,
            PushQualityTelemetryPort telemetry
    ) {
        this.retention = Objects.requireNonNull(retention, "retention");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.semanticLifecycle = Objects.requireNonNull(
                semanticLifecycle,
                "semanticLifecycle"
        );
        this.semanticArtifacts = Objects.requireNonNull(
                semanticArtifacts,
                "semanticArtifacts"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
    }

    public Mono<SyncResult> syncDue(int limit) {
        return retention.syncDueWork(clock.instant(), bounded(limit));
    }

    public Mono<Boolean> process(
            ClaimedWork work,
            int artifactPageSize,
            Duration leaseDuration
    ) {
        Objects.requireNonNull(work, "work");
        int pageSize = bounded(artifactPageSize);
        Duration lease = lease(leaseDuration);
        if (semanticWork(work.workType())) {
            return telemetry.observe(
                    Operation.RETENTION_CLEANUP,
                    DiagnosticContext.run(
                            work.leaseToken(),
                            work.runId(),
                            work.projectId(),
                            0,
                            Stage.RETENTION
                    ),
                    processSemantic(work, lease)
            );
        }
        if (work.workType() == WorkType.RUN_METADATA
                || work.workType() == WorkType.EXPORT_METADATA) {
            return Mono.error(new PushRetentionFailure(
                    "METADATA_PURGE_OWNER_REQUIRED",
                    "Metadata retention requires its dedicated purge owner"
            ));
        }
        AtomicBoolean expiredDraftHere = new AtomicBoolean();
        Mono<Boolean> cleanup = retention.loadResourceCoordinates(work)
                .flatMap(coordinates -> {
                    if (work.workType() == WorkType.DRAFT_SOURCE
                            && "UPLOADED".equals(
                            coordinates.runStatus()
                    )) {
                        expiredDraftHere.set(true);
                    }
                    return switch (work.phase()) {
                    case DISCOVERED -> prepareResource(work, coordinates)
                            .then(deleteArtifact(
                                    work,
                                    coordinates,
                                    pageSize,
                                    lease
                            ));
                    case SOURCE_EXPIRED -> deleteArtifact(
                            work,
                            coordinates,
                            pageSize,
                            lease
                    );
                    case ARTIFACT_DELETED -> finalizeDeletion(work);
                    case RESOURCE_DELETED -> retention.complete(
                            work,
                            clock.instant()
                    );
                    case METADATA_PURGED -> Mono.error(
                            new PushRetentionFailure(
                                    "RETENTION_PHASE_INVALID",
                                    "Artifact retention entered a metadata phase"
                            )
                    );
                    };
                });
        return telemetry.observe(
                        Operation.RETENTION_CLEANUP,
                        DiagnosticContext.run(
                                work.leaseToken(),
                                work.runId(),
                                work.projectId(),
                                0,
                                Stage.RETENTION
                        ),
                        cleanup
                )
                .doOnNext(completed -> {
                    if (completed && expiredDraftHere.get()) {
                        metrics.recordAbandonedUpload(
                                AbandonedReason.DRAFT_EXPIRED
                        );
                        metrics.recordRunStatus(
                                RunMetricStatus.CANCELLED
                        );
                    }
                });
    }

    public Mono<Integer> scavengeOrphans(
            Duration orphanGrace,
            int limit,
            int artifactPageSize
    ) {
        Duration grace = orphanGrace(orphanGrace);
        int boundedLimit = bounded(limit);
        int pageSize = bounded(artifactPageSize);
        return retention.claimOrphanScan(
                        RETENTION_ACTOR,
                        ORPHAN_SCAN_LEASE
                )
                .flatMap(claim -> scavengeClaimedOrphanPage(
                                claim,
                                grace,
                                boundedLimit,
                                pageSize
                        )
                        .onErrorResume(error -> releaseFailedOrphanScan(
                                claim,
                                error
                        )))
                .defaultIfEmpty(0)
                .flatMap(generalDeleted -> scavengeSemanticOrphans(
                                grace,
                                boundedLimit
                        )
                        .map(semanticDeleted -> Math.addExact(
                                generalDeleted,
                                semanticDeleted
                        )));
    }

    private Mono<Boolean> processSemantic(
            ClaimedWork work,
            Duration leaseDuration
    ) {
        return switch (work.phase()) {
            case DISCOVERED -> semanticLifecycle.expireClaimed(work)
                    .flatMap(target -> deleteSemanticArtifact(
                            work,
                            target,
                            leaseDuration
                    ));
            case SOURCE_EXPIRED -> semanticLifecycle.loadClaimed(work)
                    .flatMap(target -> deleteSemanticArtifact(
                            work,
                            target,
                            leaseDuration
                    ));
            case ARTIFACT_DELETED -> finalizeSemanticDeletion(work);
            case RESOURCE_DELETED -> retention.complete(
                    work,
                    clock.instant()
            );
            case METADATA_PURGED -> Mono.error(new PushRetentionFailure(
                    "RETENTION_PHASE_INVALID",
                    "Semantic artifact retention entered a metadata phase"
            ));
        };
    }

    private Mono<Boolean> deleteSemanticArtifact(
            ClaimedWork work,
            RetentionCleanupTarget target,
            Duration leaseDuration
    ) {
        return semanticArtifacts.deleteRetained(
                        target.coordinate(),
                        new SemanticArtifactCleanupConfirmation(
                                target.coordinate().artifactId(),
                                work.leaseToken(),
                                target.databaseObservedAt()
                        )
                )
                .then(checkpoint(
                        work,
                        WorkPhase.ARTIFACT_DELETED,
                        work.cursor(),
                        leaseDuration
                ))
                .then(finalizeSemanticDeletion(work));
    }

    private Mono<Boolean> finalizeSemanticDeletion(ClaimedWork work) {
        return semanticLifecycle.finalizeClaimed(work)
                .flatMap(finalized -> finalized
                        ? retention.complete(work, clock.instant())
                        : Mono.error(leaseLost()));
    }

    private Mono<Integer> scavengeSemanticOrphans(
            Duration grace,
            int limit
    ) {
        return semanticLifecycle.claimOrphanScan(
                        RETENTION_ACTOR,
                        ORPHAN_SCAN_LEASE
                )
                .flatMap(claim -> scavengeClaimedSemanticOrphanPage(
                                claim,
                                grace,
                                limit
                        )
                        .onErrorResume(error ->
                                releaseFailedSemanticOrphanScan(
                                        claim,
                                        error
                                )))
                .defaultIfEmpty(0);
    }

    private Mono<Integer> scavengeClaimedSemanticOrphanPage(
            PushSemanticArtifactLifecyclePort.OrphanScanClaim claim,
            Duration grace,
            int limit
    ) {
        return semanticArtifacts.findOrphanCandidates(
                        new SemanticArtifactOrphanCutoff(
                                claim.databaseObservedAt().minus(grace),
                                limit,
                                claim.afterExclusive()
                        )
                )
                .flatMap(candidates -> {
                    if (candidates.size() > limit) {
                        return Mono.error(new PushRetentionFailure(
                                "ORPHAN_PAGE_UNBOUNDED",
                                "Semantic orphan discovery exceeded its page"
                        ));
                    }
                    SemanticArtifactOrphanCursor next = candidates.stream()
                            .map(SemanticArtifactOrphanCandidate::cursor)
                            .max(SemanticArtifactOrphanCursor::compareTo)
                            .orElse(null);
                    return Flux.fromIterable(candidates)
                            .concatMap(candidate -> scavengeSemanticCandidate(
                                    claim,
                                    candidate
                            ), 1)
                            .reduce(0, Integer::sum)
                            .flatMap(deleted -> semanticLifecycle
                                    .checkpointOrphanScan(claim, next)
                                    .flatMap(checkpointed -> checkpointed
                                            ? Mono.just(deleted)
                                            : Mono.error(
                                            orphanScanLeaseLost()
                                    )));
                });
    }

    private Mono<Integer> scavengeSemanticCandidate(
            PushSemanticArtifactLifecyclePort.OrphanScanClaim claim,
            SemanticArtifactOrphanCandidate candidate
    ) {
        return semanticLifecycle.fenceOrphan(claim, candidate)
                .flatMap(deleteClaim -> deleteSemanticOrphan(deleteClaim)
                        .map(completed -> completed ? 1 : 0))
                .defaultIfEmpty(0);
    }

    private Mono<Boolean> deleteSemanticOrphan(
            ArtifactDeleteClaim claim
    ) {
        return semanticArtifacts.deleteRetained(
                        claim.coordinate(),
                        new SemanticArtifactCleanupConfirmation(
                                claim.coordinate().artifactId(),
                                claim.deleteToken(),
                                claim.databaseObservedAt()
                        )
                )
                .then(semanticLifecycle.completeDeleteClaim(claim));
    }

    private Mono<Integer> releaseFailedSemanticOrphanScan(
            PushSemanticArtifactLifecyclePort.OrphanScanClaim claim,
            Throwable failure
    ) {
        return semanticLifecycle.releaseOrphanScan(claim)
                .onErrorResume(releaseFailure -> {
                    failure.addSuppressed(releaseFailure);
                    return Mono.just(false);
                })
                .then(Mono.error(failure));
    }

    private Mono<Integer> scavengeClaimedOrphanPage(
            OrphanScanClaim claim,
            Duration grace,
            int limit,
            int pageSize
    ) {
        return artifacts.findOrphanCandidates(
                        new ArtifactOrphanCutoff(
                                claim.databaseObservedAt().minus(grace),
                                limit,
                                claim.afterExclusive()
                        )
                )
                .flatMap(candidates -> {
                    if (candidates.size() > limit) {
                        return Mono.error(new PushRetentionFailure(
                                "ORPHAN_PAGE_UNBOUNDED",
                                "Orphan discovery exceeded its bounded page"
                        ));
                    }
                    ArtifactOrphanCursor next = candidates.stream()
                            .map(ArtifactOrphanCandidate::cursor)
                            .max(ArtifactOrphanCursor::compareTo)
                            .orElse(null);
                    return Flux.fromIterable(candidates)
                            .concatMap(candidate -> scavengeCandidate(
                                    candidate,
                                    pageSize
                            ), 1)
                            .reduce(0, Integer::sum)
                            .flatMap(deleted ->
                                    retention.checkpointOrphanScan(
                                                    claim,
                                                    next
                                            )
                                            .flatMap(checkpointed ->
                                                    checkpointed
                                                            ? Mono.just(deleted)
                                                            : Mono.error(
                                                            orphanScanLeaseLost()
                                                    ))
                            );
                });
    }

    private Mono<Integer> releaseFailedOrphanScan(
            OrphanScanClaim claim,
            Throwable failure
    ) {
        return retention.releaseOrphanScan(claim)
                .onErrorResume(releaseFailure -> {
                    failure.addSuppressed(releaseFailure);
                    return Mono.just(false);
                })
                .then(Mono.error(failure));
    }

    private Mono<Void> prepareResource(
            ClaimedWork work,
            ResourceCoordinates coordinates
    ) {
        Mono<Void> lifecycle = work.workType() == WorkType.DRAFT_SOURCE
                ? expireDraftLifecycle(coordinates)
                : Mono.empty();
        return lifecycle.then(retention.expireClaimedResource(
                        work,
                        clock.instant()
                )
                .flatMap(expired -> expired
                        ? Mono.<Void>empty()
                        : Mono.error(leaseLost())));
    }

    private Mono<Void> expireDraftLifecycle(
            ResourceCoordinates coordinates
    ) {
        if ("UPLOADED".equals(coordinates.runStatus())) {
            return commands.expireDraft(new ExpireDraft(
                            coordinates.projectId(),
                            coordinates.runId(),
                            RETENTION_ACTOR,
                            coordinates.databaseObservedAt()
                    ))
                    .then();
        }
        if ("CANCELLED".equals(coordinates.runStatus())
                && coordinates.sourceState() != null) {
            return Mono.empty();
        }
        return Mono.error(new PushRetentionFailure(
                "DRAFT_RETENTION_STATE_INVALID",
                "Draft retention resource is not an abandoned draft"
        ));
    }

    private Mono<Boolean> deleteArtifact(
            ClaimedWork work,
            ResourceCoordinates coordinates,
            int pageSize,
            Duration leaseDuration
    ) {
        DatabaseCleanupConfirmation confirmation =
                new DatabaseCleanupConfirmation(
                        true,
                        coordinates.databaseObservedAt()
                );
        if (work.workType() == WorkType.EXPORT_ARTIFACT) {
            return deleteExportArtifact(work, coordinates)
                    .then(checkpoint(
                            work,
                            WorkPhase.ARTIFACT_DELETED,
                            work.cursor(),
                            leaseDuration
                    ))
                    .then(finalizeDeletion(work));
        }
        ArtifactRunCoordinate run = new ArtifactRunCoordinate(
                coordinates.projectId(),
                coordinates.runId()
        );
        return artifacts.deleteSourceArtifact(
                        run,
                        SourceArtifactKind.COMMITTED_SOURCE,
                        confirmation
                )
                .then(artifacts.deleteSourceArtifact(
                        run,
                        SourceArtifactKind.UPLOAD_PARTIAL,
                        confirmation
                ))
                .then(deleteNormalizedPages(
                        work,
                        run,
                        confirmation,
                        pageSize,
                        leaseDuration,
                        work.cursor()
                ))
                .flatMap(cursor -> checkpoint(
                        work,
                        WorkPhase.ARTIFACT_DELETED,
                        cursor,
                        leaseDuration
                ))
                .then(artifacts.deleteEmptyRunDirectories(
                        run,
                        confirmation
                ))
                .then(finalizeDeletion(work));
    }

    private Mono<Void> deleteExportArtifact(
            ClaimedWork work,
            ResourceCoordinates coordinates
    ) {
        if (coordinates.artifactLocator() == null) {
            return Mono.empty();
        }
        UUID artifactId = exportArtifactId(coordinates);
        return artifacts.deleteExport(
                work.projectId(),
                work.runId(),
                artifactId
        );
    }

    private Mono<Long> deleteNormalizedPages(
            ClaimedWork work,
            ArtifactRunCoordinate run,
            DatabaseCleanupConfirmation confirmation,
            int pageSize,
            Duration leaseDuration,
            long cursor
    ) {
        return Mono.defer(() -> artifacts.deleteNormalizedArtifactPage(
                        run,
                        pageSize,
                        confirmation
                )
                .flatMap(page -> afterNormalizedPage(
                        work,
                        run,
                        confirmation,
                        pageSize,
                        leaseDuration,
                        cursor,
                        page
                )));
    }

    private Mono<Long> afterNormalizedPage(
            ClaimedWork work,
            ArtifactRunCoordinate run,
            DatabaseCleanupConfirmation confirmation,
            int pageSize,
            Duration leaseDuration,
            long cursor,
            ArtifactCleanupPage page
    ) {
        long nextCursor;
        try {
            nextCursor = Math.addExact(cursor, page.deleted());
        } catch (ArithmeticException exception) {
            return Mono.error(new PushRetentionFailure(
                    "RETENTION_CURSOR_OVERFLOW",
                    "Retention artifact cursor overflowed"
            ));
        }
        if (page.complete()) {
            return Mono.just(nextCursor);
        }
        if (page.deleted() == 0) {
            return Mono.error(new PushRetentionFailure(
                    "RETENTION_ARTIFACT_STALLED",
                    "Retention artifact page made no progress"
            ));
        }
        return checkpoint(
                        work,
                        WorkPhase.SOURCE_EXPIRED,
                        nextCursor,
                        leaseDuration
                )
                .then(deleteNormalizedPages(
                        work,
                        run,
                        confirmation,
                        pageSize,
                        leaseDuration,
                        nextCursor
                ));
    }

    private Mono<Void> checkpoint(
            ClaimedWork work,
            WorkPhase phase,
            long cursor,
            Duration leaseDuration
    ) {
        return retention.checkpoint(
                        work,
                        phase,
                        cursor,
                        clock.instant(),
                        leaseDuration
                )
                .flatMap(updated -> updated
                        ? Mono.<Void>empty()
                        : Mono.error(leaseLost()));
    }

    private Mono<Boolean> finalizeDeletion(ClaimedWork work) {
        return retention.finalizeClaimedDeletion(
                        work,
                        clock.instant()
                )
                .flatMap(finalized -> finalized
                        ? Mono.just(true)
                        : Mono.error(leaseLost()));
    }

    private Mono<Integer> scavengeCandidate(
            ArtifactOrphanCandidate candidate,
        int pageSize
    ) {
        if (candidate instanceof SourceArtifactCandidate source) {
            return scavengeSourceCandidate(source, pageSize);
        }
        if (candidate instanceof StagedLeaseArtifactCandidate staged) {
            return scavengeStagedCandidate(staged, pageSize);
        }
        return Mono.error(new PushRetentionFailure(
                "ORPHAN_CANDIDATE_INVALID",
                "Unsupported retention orphan candidate"
        ));
    }

    private Mono<Integer> scavengeSourceCandidate(
            SourceArtifactCandidate candidate,
            int pageSize
    ) {
        return retention.runExists(
                        candidate.run().projectId(),
                        candidate.run().runId()
                )
                .flatMap(runExists -> {
            boolean delete = candidate.kind()
                    == SourceArtifactKind.UPLOAD_PARTIAL
                    || !runExists;
            if (!delete) {
                return Mono.just(0);
            }
            return retention.databaseTime()
                    .flatMap(databaseNow -> {
                        DatabaseCleanupConfirmation confirmation =
                                confirmation(databaseNow);
                        Mono<Void> cleanup = artifacts.deleteSourceArtifact(
                                candidate.run(),
                                candidate.kind(),
                                confirmation
                        );
                        if (!runExists) {
                            cleanup = cleanup.then(
                                            deleteOrphanNormalizedPages(
                                                    candidate.run(),
                                                    pageSize,
                                                    confirmation
                                            )
                                    )
                                    .then(artifacts
                                            .deleteEmptyRunDirectories(
                                                    candidate.run(),
                                                    confirmation
                                            ))
                                    .then();
                        }
                        return cleanup;
                    })
                    .thenReturn(1);
        });
    }

    private Mono<Void> deleteOrphanNormalizedPages(
            ArtifactRunCoordinate run,
            int pageSize,
            DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.defer(() -> artifacts.deleteNormalizedArtifactPage(
                        run,
                        pageSize,
                        confirmation
                )
                .flatMap(page -> {
                    if (page.complete()) {
                        return Mono.empty();
                    }
                    if (page.deleted() == 0) {
                        return Mono.error(new PushRetentionFailure(
                                "ORPHAN_ARTIFACT_STALLED",
                                "Orphan normalized artifact page made "
                                        + "no progress"
                        ));
                    }
                    return deleteOrphanNormalizedPages(
                            run,
                            pageSize,
                            confirmation
                    );
                }));
    }

    private Mono<Integer> scavengeStagedCandidate(
            StagedLeaseArtifactCandidate candidate,
            int pageSize
    ) {
        StagedLeaseCoordinate lease = candidate.lease();
        return retention.isStagingLeaseActive(
                        lease.run().projectId(),
                        lease.run().runId(),
                        lease.leaseToken()
                )
                .flatMap(active -> active
                        ? Mono.just(0)
                        : retention.databaseTime()
                                .flatMap(databaseNow -> {
                                    DatabaseCleanupConfirmation confirmation =
                                            confirmation(databaseNow);
                                    return deleteStagingPages(
                                                lease,
                                                pageSize,
                                                confirmation
                                        )
                                            .then(artifacts
                                                    .deleteEmptyRunDirectories(
                                                            lease.run(),
                                                            confirmation
                                                    ));
                                })
                                .thenReturn(1));
    }

    private Mono<Void> deleteStagingPages(
            StagedLeaseCoordinate lease,
            int pageSize,
            DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.defer(() -> artifacts.deleteRunStaging(
                        lease,
                        pageSize,
                        confirmation
                )
                .flatMap(page -> {
                    if (page.complete()) {
                        return Mono.empty();
                    }
                    if (page.deleted() == 0) {
                        return Mono.error(new PushRetentionFailure(
                                "ORPHAN_ARTIFACT_STALLED",
                                "Orphan artifact page made no progress"
                        ));
                    }
                    return deleteStagingPages(
                            lease,
                            pageSize,
                            confirmation
                    );
                }));
    }

    private static DatabaseCleanupConfirmation confirmation(
            Instant databaseObservedAt
    ) {
        return new DatabaseCleanupConfirmation(true, databaseObservedAt);
    }

    private static PushRetentionFailure leaseLost() {
        return new PushRetentionFailure(
                "RETENTION_LEASE_LOST",
                "Push Quality retention lease was lost"
        );
    }

    private static PushRetentionFailure orphanScanLeaseLost() {
        return new PushRetentionFailure(
                "ORPHAN_SCAN_LEASE_LOST",
                "Push Quality orphan scan lease was lost"
        );
    }

    static UUID exportArtifactId(ResourceCoordinates coordinates) {
        String prefix = "pushquality://projects/" + coordinates.projectId()
                + "/runs/" + coordinates.runId() + "/exports/";
        String locator = coordinates.artifactLocator();
        if (locator == null || !locator.startsWith(prefix)) {
            throw new PushRetentionFailure(
                    "EXPORT_ARTIFACT_LOCATOR_INVALID",
                    "Stored Push Quality export locator is invalid"
            );
        }
        String suffix = locator.substring(prefix.length());
        if (suffix.contains("/") || suffix.contains("\\")) {
            throw new PushRetentionFailure(
                    "EXPORT_ARTIFACT_LOCATOR_INVALID",
                    "Stored Push Quality export locator is invalid"
            );
        }
        try {
            return UUID.fromString(suffix);
        } catch (RuntimeException exception) {
            throw new PushRetentionFailure(
                    "EXPORT_ARTIFACT_LOCATOR_INVALID",
                    "Stored Push Quality export locator is invalid"
            );
        }
    }

    private static boolean semanticWork(WorkType workType) {
        return workType == WorkType.SEMANTIC_BATCH_INPUT
                || workType == WorkType.SEMANTIC_STAGE_RESULT;
    }

    private static int bounded(int value) {
        if (value < 1 || value > 500) {
            throw new IllegalArgumentException(
                    "retention limit must be within [1, 500]"
            );
        }
        return value;
    }

    private static Duration lease(Duration value) {
        Objects.requireNonNull(value, "leaseDuration");
        if (value.compareTo(Duration.ofSeconds(5)) < 0
                || value.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException(
                    "retention leaseDuration must be between 5s and 5m"
            );
        }
        return value;
    }

    private static Duration orphanGrace(Duration value) {
        Objects.requireNonNull(value, "orphanGrace");
        if (value.compareTo(Duration.ofMinutes(15)) < 0
                || value.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException(
                    "retention orphanGrace must be between 15m and 7d"
            );
        }
        return value;
    }
}
