package com.svedentsov.qa.audit.export;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(prefix = "app.audit.export", name = "enabled", havingValue = "true")
public final class AuditExportWorker {

    private final AuditExportProcessor processor;
    private final AuditExportJobRepository jobs;
    private final AuditExportMetrics metrics;
    private final String owner = "audit-export-" + UUID.randomUUID();
    private final AtomicBoolean polling = new AtomicBoolean();

    public AuditExportWorker(
            AuditExportProcessor processor,
            AuditExportJobRepository jobs,
            AuditExportMetrics metrics
    ) {
        this.processor = processor;
        this.jobs = jobs;
        this.metrics = metrics;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.export.poll-delay:PT1S}",
            initialDelayString = "${app.audit.export.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return jobs.backlog(java.time.Instant.now())
                    .doOnNext(metrics::update)
                    .onErrorResume(error -> {
                        metrics.monitorFailed();
                        return Mono.empty();
                    })
                    .then(processor.processNext(owner))
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }
}
