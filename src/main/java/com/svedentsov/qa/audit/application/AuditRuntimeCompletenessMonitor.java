package com.svedentsov.qa.audit.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

/** Periodically refreshes bounded aggregate metrics without exposing source identifiers. */
@Component
@ConditionalOnProperty(
        prefix = "app.audit.operations",
        name = "monitoring-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public final class AuditRuntimeCompletenessMonitor {

    private final AuditRuntimeCompletenessService service;
    private final AuditOperationsMetrics operationsMetrics;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean();

    public AuditRuntimeCompletenessMonitor(
            AuditRuntimeCompletenessService service,
            AuditOperationsMetrics operationsMetrics
    ) {
        this.service = service;
        this.operationsMetrics = operationsMetrics;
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
            return service.snapshot()
                    .doOnNext(operationsMetrics::runtimeCompleteness)
                    .doOnError(ignored -> {
                        operationsMetrics.runtimeCompleteness(null);
                        operationsMetrics.monitoringFailed();
                    })
                    .doFinally(ignored -> refreshInProgress.set(false))
                    .then();
        });
    }
}
