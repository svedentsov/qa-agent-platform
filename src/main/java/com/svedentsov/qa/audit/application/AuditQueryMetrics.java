package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Aggregate-only query telemetry without actor, scope, filter or correlation labels. */
@Component
public final class AuditQueryMetrics {

    private final MeterRegistry registry;
    private final Timer duration;
    private final Counter failures;

    public AuditQueryMetrics(MeterRegistry registry) {
        this.registry = registry;
        duration = registry.timer("audit.query.duration");
        failures = registry.counter("audit.query.failures");
    }

    <T> Mono<T> record(Mono<T> query) {
        return Mono.defer(() -> {
            Timer.Sample sample = Timer.start(registry);
            return query
                    .doOnError(ignored -> failures.increment())
                    .doFinally(ignored -> sample.stop(duration));
        });
    }
}
