package com.svedentsov.qa.audit.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.audit.assistant-turn",
        name = "projector-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AssistantTurnAuditProjectionScheduler {

    private final AssistantTurnAuditProjector projector;
    private final AssistantTurnAuditProjectionMetrics metrics;
    private final int batchSize;
    private final AtomicBoolean polling = new AtomicBoolean();

    public AssistantTurnAuditProjectionScheduler(
            AssistantTurnAuditProjector projector,
            AssistantTurnAuditProjectionMetrics metrics,
            @Value("${app.audit.assistant-turn.batch-size:100}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.audit.assistant-turn.batch-size must be between 1 and 500");
        }
        this.projector = projector;
        this.metrics = metrics;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.audit.assistant-turn.poll-delay:PT2S}",
            initialDelayString = "${app.audit.assistant-turn.initial-delay:PT8S}"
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
