package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.audit.schedule",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ScheduleAuditProjectionScheduler {

    private final ScheduleAuditProjector projector;
    private final Counter projected;
    private final Counter failures;
    private final int batchSize;
    private final AtomicBoolean polling = new AtomicBoolean();

    public ScheduleAuditProjectionScheduler(
            ScheduleAuditProjector projector,
            MeterRegistry registry,
            @Value("${app.audit.schedule.batch-size:100}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.audit.schedule.batch-size must be between 1 and 500");
        }
        this.projector = projector;
        this.projected = registry.counter("audit.schedule.projection.events");
        this.failures = registry.counter("audit.schedule.projection.failures");
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.schedule.poll-delay:PT5S}",
            initialDelayString = "${app.audit.schedule.initial-delay:PT15S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return projector.projectBatch(batchSize)
                    .doOnNext(value -> projected.increment(Math.max(0L, value)))
                    .doOnError(ignored -> failures.increment())
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }
}
