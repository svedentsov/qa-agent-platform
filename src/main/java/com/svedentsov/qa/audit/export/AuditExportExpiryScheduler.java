package com.svedentsov.qa.audit.export;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public final class AuditExportExpiryScheduler {

    private final AuditExportJobRepository jobs;
    private final AuditExportArtifactStore artifacts;
    private final AuditExportMetrics metrics;
    private final AuditExportProperties properties;
    private final Clock clock = Clock.systemUTC();
    private final AtomicBoolean polling = new AtomicBoolean();

    public AuditExportExpiryScheduler(
            AuditExportJobRepository jobs,
            AuditExportArtifactStore artifacts,
            AuditExportMetrics metrics,
            AuditExportProperties properties
    ) {
        this.jobs = jobs;
        this.artifacts = artifacts;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.export.cleanup-delay:PT1M}",
            initialDelayString = "${app.audit.export.cleanup-initial-delay:PT1M}"
    )
    Mono<Void> cleanup() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            var now = clock.instant();
            return jobs.backlog(now)
                    .doOnNext(metrics::update)
                    .onErrorResume(error -> {
                        metrics.monitorFailed();
                        return Mono.empty();
                    })
                    .then(jobs.expireDue(now, 100))
                    .doOnNext(expired -> metrics.expired(expired.size()))
                    .then(jobs.artifactsAwaitingCleanup(properties.metadataPurgeBatch()))
                    .flatMapMany(Flux::fromIterable)
                    .concatMap(job -> cleanupArtifact(job, now))
                    .then(artifacts.cleanupPartialsBefore(
                            now.minus(properties.lease()).minus(Duration.ofMinutes(1))
                    ))
                    .then(jobs.purgeTerminalBefore(
                            now.minus(properties.metadataRetention()),
                            properties.metadataPurgeBatch()
                    ))
                    .doOnNext(metrics::metadataPurged)
                    .then()
                    .doOnError(ignored -> metrics.cleanupFailed())
                    .doFinally(ignored -> polling.set(false));
        });
    }

    private Mono<Void> cleanupArtifact(AuditExportJob job, java.time.Instant cleanedAt) {
        String artifactRef = job.artifactRef() == null
                ? job.jobId() + ".audx"
                : job.artifactRef();
        return artifacts.delete(job.jobId(), artifactRef)
                .then(jobs.markArtifactCleaned(job.jobId(), cleanedAt))
                .doOnNext(changed -> {
                    if (changed) {
                        metrics.cleanupRepaired();
                    }
                })
                .then()
                .onErrorResume(error -> {
                    metrics.cleanupFailed();
                    return Mono.empty();
                });
    }
}
