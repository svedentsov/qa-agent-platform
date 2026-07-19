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
        prefix = "app.audit.legacy-agent-history",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class LegacyAgentExecutionAuditProjectionScheduler {

    private final LegacyAgentExecutionAuditProjector projector;
    private final Counter projected;
    private final Counter failures;
    private final int batchSize;
    private final AtomicBoolean polling = new AtomicBoolean();

    public LegacyAgentExecutionAuditProjectionScheduler(
            LegacyAgentExecutionAuditProjector projector,
            MeterRegistry registry,
            @Value("${app.audit.legacy-agent-history.batch-size:100}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException(
                    "app.audit.legacy-agent-history.batch-size must be between 1 and 500"
            );
        }
        this.projector = projector;
        this.projected = registry.counter("audit.legacy_agent_history.projection.events");
        this.failures = registry.counter("audit.legacy_agent_history.projection.failures");
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.legacy-agent-history.poll-delay:PT30S}",
            initialDelayString = "${app.audit.legacy-agent-history.initial-delay:PT30S}"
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
