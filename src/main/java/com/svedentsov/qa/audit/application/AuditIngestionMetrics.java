package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditCategory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Aggregate-only ingestion metrics. Category is a closed catalog enum; no identifiers are tags. */
@Component
public final class AuditIngestionMetrics {

    private final Map<AuditCategory, Counter> appended = new EnumMap<>(AuditCategory.class);
    private final Counter appendFailures;
    private final Counter rejected;
    private final AtomicLong concurrentAppends = new AtomicLong();

    public AuditIngestionMetrics(MeterRegistry registry) {
        for (AuditCategory category : AuditCategory.values()) {
            appended.put(category, registry.counter(
                    "audit.events.appended", "category", category.name()
            ));
        }
        appendFailures = registry.counter("audit.event.append.failures");
        rejected = registry.counter("audit.events.rejected");
        registry.gauge("audit.event.append.in.flight", concurrentAppends, AtomicLong::doubleValue);
    }

    void appended(AuditCategory category) {
        appended.get(category).increment();
    }

    void appendFailed() {
        appendFailures.increment();
    }

    void rejected() {
        rejected.increment();
    }

    /**
     * Tracks the number of canonical append operations currently awaiting completion.
     * The gauge has no dynamic tags, so Prometheus can safely derive a bounded
     * max-over-time concurrency baseline across instances.
     */
    <T> Mono<T> trackAppend(Mono<T> operation) {
        Objects.requireNonNull(operation, "operation");
        return Mono.defer(() -> {
            concurrentAppends.incrementAndGet();
            return operation.doFinally(ignored -> concurrentAppends.decrementAndGet());
        });
    }
}
