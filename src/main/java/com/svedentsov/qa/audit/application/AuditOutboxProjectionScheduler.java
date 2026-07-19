package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.audit.outbox",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AuditOutboxProjectionScheduler {

    private final AuditOutboxProjector projector;
    private final AuditOutboxRepository repository;
    private final AuditOutboxMetrics metrics;
    private final int batchSize;
    private final Duration lease;
    private final String owner = "audit-projector-" + UUID.randomUUID();
    private final AtomicBoolean polling = new AtomicBoolean();

    public AuditOutboxProjectionScheduler(
            AuditOutboxProjector projector,
            AuditOutboxRepository repository,
            AuditOutboxMetrics metrics,
            @Value("${app.audit.outbox.batch-size:100}") int batchSize,
            @Value("${app.audit.outbox.lease:PT30S}") Duration lease
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.audit.outbox.batch-size must be between 1 and 500");
        }
        if (lease == null || lease.isNegative() || lease.isZero() || lease.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("app.audit.outbox.lease must be between 1ms and 5m");
        }
        this.projector = projector;
        this.repository = repository;
        this.metrics = metrics;
        this.batchSize = batchSize;
        this.lease = lease;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.outbox.poll-delay:PT1S}",
            initialDelayString = "${app.audit.outbox.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return projector.projectBatch(owner, batchSize, lease)
                    .doOnNext(metrics::projected)
                    .then(repository.healthSnapshot())
                    .doOnNext(metrics::update)
                    .doOnError(ignored -> metrics.pollFailed())
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }
}
