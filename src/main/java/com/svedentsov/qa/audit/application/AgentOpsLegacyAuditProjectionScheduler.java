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
        prefix = "app.audit.agentops-legacy",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AgentOpsLegacyAuditProjectionScheduler {

    private final AgentOpsLegacyAuditProjector projector;
    private final Counter projected;
    private final Counter failures;
    private final int batchSize;
    private final AtomicBoolean polling = new AtomicBoolean();

    public AgentOpsLegacyAuditProjectionScheduler(
            AgentOpsLegacyAuditProjector projector,
            MeterRegistry registry,
            @Value("${app.audit.agentops-legacy.batch-size:100}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.audit.agentops-legacy.batch-size must be between 1 and 500");
        }
        this.projector = projector;
        this.projected = registry.counter("audit.agentops.legacy.projection.events");
        this.failures = registry.counter("audit.agentops.legacy.projection.failures");
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.agentops-legacy.poll-delay:PT5S}",
            initialDelayString = "${app.audit.agentops-legacy.initial-delay:PT20S}"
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
