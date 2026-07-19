package com.svedentsov.qa.audit.export;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public final class AuditExportProcessor {

    private static final Duration PAGE_TIMEOUT = Duration.ofSeconds(30);

    private final AuditExportProperties properties;
    private final AuditExportJobRepository jobs;
    private final AuditExportRowSource rows;
    private final AuditExportArtifactStore artifacts;
    private final AuditExportSerializer serializer;
    private final AuditExportAuditTrail trail;
    private final AuditExportMetrics metrics;
    private final AuditExportUnitOfWork unitOfWork;
    private final Clock clock;

    @Autowired
    public AuditExportProcessor(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportSerializer serializer,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            AuditExportUnitOfWork unitOfWork
    ) {
        this(properties, jobs, rows, artifacts, serializer, trail, metrics, unitOfWork,
                Clock.systemUTC());
    }

    AuditExportProcessor(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportSerializer serializer,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics
    ) {
        this(properties, jobs, rows, artifacts, serializer, trail, metrics,
                AuditExportUnitOfWork.passthroughForTesting(), Clock.systemUTC());
    }

    AuditExportProcessor(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportSerializer serializer,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            Clock clock
    ) {
        this(properties, jobs, rows, artifacts, serializer, trail, metrics,
                AuditExportUnitOfWork.passthroughForTesting(), clock);
    }

    AuditExportProcessor(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportSerializer serializer,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            AuditExportUnitOfWork unitOfWork,
            Clock clock
    ) {
        this.properties = properties;
        this.jobs = jobs;
        this.rows = rows;
        this.artifacts = artifacts;
        this.serializer = serializer;
        this.trail = trail;
        this.metrics = metrics;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    public Mono<Boolean> processNext(String owner) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            Instant now = clock.instant();
            return jobs.claimNext(owner, now, properties.lease())
                    .flatMap(job -> generate(job, owner))
                    .defaultIfEmpty(false);
        });
    }

    private Mono<Boolean> generate(AuditExportJob job, String leaseOwner) {
        return artifacts.write(job.jobId(), output -> serializer.write(
                        output,
                        job,
                        properties.pageSize(),
                        properties.maxRows(),
                        properties.maxBytes(),
                        (afterOccurredAt, afterEventId, pageSize) -> rows.page(
                                        job.filter(), job.authorizedScope(), job.snapshotAt(),
                                        afterOccurredAt, afterEventId, pageSize
                                )
                                .block(PAGE_TIMEOUT)
                ))
                .timeout(properties.lease())
                .materialize()
                .flatMap(signal -> {
                    if (signal.hasValue()) {
                        return complete(job, leaseOwner, signal.get());
                    }
                    Throwable error = signal.getThrowable() == null
                            ? new IllegalStateException("Audit export artifact writer returned no result")
                            : signal.getThrowable();
                    return fail(job, leaseOwner, failureCode(error));
                });
    }

    private Mono<Boolean> complete(
            AuditExportJob job,
            String leaseOwner,
            AuditExportArtifactStore.StoredArtifact stored
    ) {
        Instant completedAt = clock.instant();
        Mono<Boolean> transition = jobs.complete(
                        job.jobId(), leaseOwner, stored.rowCount(), stored.byteCount(),
                        stored.artifactRef(), stored.digest(), completedAt
                )
                .flatMap(changed -> changed
                        ? trail.completed(job, stored.rowCount(), completedAt).thenReturn(true)
                        : Mono.just(false));
        return unitOfWork.execute(transition)
                .flatMap(changed -> {
                    if (changed) {
                        metrics.completed();
                        return Mono.just(true);
                    }
                    return resolveAmbiguousCompletion(job, true);
                })
                .onErrorResume(error -> fail(job, leaseOwner, "COMPLETION_AUDIT_FAILED"));
    }

    private Mono<Boolean> fail(AuditExportJob job, String leaseOwner, String failureCode) {
        Instant failedAt = clock.instant();
        Mono<Boolean> transition = jobs.fail(job.jobId(), leaseOwner, failureCode, failedAt)
                .flatMap(changed -> changed
                        ? trail.failed(job, failureCode, failedAt).thenReturn(true)
                        : Mono.just(false));
        return unitOfWork.execute(transition)
                .flatMap(changed -> {
                    if (!changed) {
                        return resolveAmbiguousCompletion(job, false);
                    }
                    metrics.failed();
                    return cleanupTerminalArtifact(job).thenReturn(false);
                });
    }

    private Mono<Boolean> resolveAmbiguousCompletion(AuditExportJob job, boolean cleanupTerminal) {
        return jobs.findOwned(job.jobId(), job.requesterId())
                .flatMap(current -> {
                    if (current.status() == AuditExportStatus.COMPLETED) {
                        return Mono.just(true);
                    }
                    if (cleanupTerminal && isCleanupTerminal(current.status())) {
                        return cleanupTerminalArtifact(current).thenReturn(false);
                    }
                    return Mono.just(false);
                })
                .defaultIfEmpty(false);
    }

    private boolean isCleanupTerminal(AuditExportStatus status) {
        return status == AuditExportStatus.FAILED
                || status == AuditExportStatus.CANCELLED
                || status == AuditExportStatus.EXPIRED
                || status == AuditExportStatus.DOWNLOADED;
    }

    private Mono<Void> cleanupTerminalArtifact(AuditExportJob job) {
        String artifactRef = job.artifactRef() == null
                ? job.jobId() + ".audx"
                : job.artifactRef();
        return artifacts.delete(job.jobId(), artifactRef)
                .then(Mono.defer(() -> jobs.markArtifactCleaned(job.jobId(), clock.instant())))
                .then()
                .onErrorResume(error -> {
                    metrics.cleanupFailed();
                    return Mono.empty();
                });
    }

    private static String failureCode(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof AuditExportSerializer.ExportLimitException
                    || current instanceof AuditExportException export
                    && "AUDIT_EXPORT_LIMIT_EXCEEDED".equals(export.code())) {
                return "EXPORT_LIMIT_EXCEEDED";
            }
            if (current instanceof java.util.concurrent.TimeoutException) {
                return "ARTIFACT_GENERATION_TIMEOUT";
            }
            current = current.getCause();
        }
        return "ARTIFACT_GENERATION_FAILED";
    }
}
