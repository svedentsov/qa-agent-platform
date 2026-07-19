package com.svedentsov.qa.audit.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.audit.operations",
        name = "monitoring-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public final class AuditOperationsMonitor {

    private final AuditOperationsSnapshotProvider snapshotProvider;
    private final AuditOperationsMetrics metrics;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean();

    public AuditOperationsMonitor(
            AuditOperationsSnapshotProvider snapshotProvider,
            AuditOperationsMetrics metrics
    ) {
        this.snapshotProvider = snapshotProvider;
        this.metrics = metrics;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.operations.monitoring-interval:PT1M}",
            initialDelayString = "${app.audit.operations.monitoring-initial-delay:PT30S}"
    )
    Mono<Void> refresh() {
        return Mono.defer(() -> {
            if (!refreshInProgress.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return snapshotProvider.snapshot()
                    .doOnNext(metrics::update)
                    .doOnError(ignored -> metrics.monitoringFailed())
                    .doFinally(ignored -> refreshInProgress.set(false))
                    .then();
        });
    }
}
