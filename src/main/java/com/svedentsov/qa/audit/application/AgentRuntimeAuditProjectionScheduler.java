package com.svedentsov.qa.audit.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.audit.agent-runtime",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AgentRuntimeAuditProjectionScheduler {

    private final AgentRuntimeAuditProjector projector;
    private final AgentRuntimeAuditProjectionMetrics metrics;
    private final int batchSize;
    private final AtomicBoolean polling = new AtomicBoolean();

    public AgentRuntimeAuditProjectionScheduler(
            AgentRuntimeAuditProjector projector,
            AgentRuntimeAuditProjectionMetrics metrics,
            @Value("${app.audit.agent-runtime.batch-size:100}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.audit.agent-runtime.batch-size must be between 1 and 500");
        }
        this.projector = projector;
        this.metrics = metrics;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.agent-runtime.poll-delay:PT2S}",
            initialDelayString = "${app.audit.agent-runtime.initial-delay:PT10S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return projector.projectBatch(batchSize)
                    .doOnNext(metrics::projected)
                    .doOnError(ignored -> metrics.failed())
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }
}
