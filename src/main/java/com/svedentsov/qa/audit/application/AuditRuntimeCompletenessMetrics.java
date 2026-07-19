package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Fixed-cardinality, identifier-free metrics for the latest bounded expectation window. */
@Component
public final class AuditRuntimeCompletenessMetrics {

    private final ProducerGauges aggregate;
    private final Map<String, ProducerGauges> producers;
    private final AtomicLong instrumentedEventTypes = new AtomicLong();
    private final AtomicLong catalogEventTypes = new AtomicLong();
    private final AtomicLong breadthPermille = new AtomicLong();
    private final AtomicLong probeAvailable = new AtomicLong();

    public AuditRuntimeCompletenessMetrics(MeterRegistry registry) {
        // Prometheus requires every series under one metric name to expose the same
        // tag keys. Keep the aggregate in the same closed source_class dimension.
        aggregate = new ProducerGauges(registry, Tags.of("source_class", "all"));
        LinkedHashMap<String, ProducerGauges> producerGauges = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().forEach((producerId, definition) ->
                producerGauges.put(
                        producerId,
                        new ProducerGauges(
                                registry,
                                Tags.of("source_class", definition.metricSourceClass())
                        )
                )
        );
        producers = Map.copyOf(producerGauges);
        registry.gauge(
                "audit.source.runtime.instrumented.event.types",
                instrumentedEventTypes,
                AtomicLong::doubleValue
        );
        registry.gauge(
                "audit.source.runtime.catalog.event.types",
                catalogEventTypes,
                AtomicLong::doubleValue
        );
        registry.gauge(
                "audit.source.runtime.instrumented.coverage.ratio",
                breadthPermille,
                value -> value.doubleValue() / 1000.0d
        );
        registry.gauge(
                "audit.source.runtime.instrumented.probe.available",
                probeAvailable,
                AtomicLong::doubleValue
        );
        instrumentedEventTypes.set(AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size());
        catalogEventTypes.set(AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount());
        breadthPermille.set(Math.round(
                1000.0d * instrumentedEventTypes.get() / catalogEventTypes.get()
        ));
    }

    public void update(AuditRuntimeCompletenessSnapshot snapshot) {
        if (snapshot == null || !snapshot.probeAvailable()) {
            unavailable();
            return;
        }
        probeAvailable.set(1);
        aggregate.update(
                snapshot.expectedEvents(),
                snapshot.actualEvents(),
                snapshot.missingEvents(),
                snapshot.duplicateEvents(),
                snapshot.eventTypeMismatches(),
                snapshot.integrityMismatches(),
                snapshot.pendingExpectations()
        );
        producers.forEach((producerId, gauges) -> {
            AuditRuntimeProducerCompleteness value = snapshot.producers().get(producerId);
            gauges.update(
                    value.expectedEvents(),
                    value.actualEvents(),
                    value.missingEvents(),
                    value.duplicateEvents(),
                    value.eventTypeMismatches(),
                    value.integrityMismatches(),
                    value.pendingExpectations()
            );
        });
    }

    public void unavailable() {
        probeAvailable.set(0);
        aggregate.reset();
        producers.values().forEach(ProducerGauges::reset);
    }

    private static final class ProducerGauges {

        private final AtomicLong expected = new AtomicLong();
        private final AtomicLong actual = new AtomicLong();
        private final AtomicLong missing = new AtomicLong();
        private final AtomicLong duplicates = new AtomicLong();
        private final AtomicLong typeMismatches = new AtomicLong();
        private final AtomicLong integrityMismatches = new AtomicLong();
        private final AtomicLong pending = new AtomicLong();

        private ProducerGauges(MeterRegistry registry, Tags tags) {
            registry.gauge("audit.source.runtime.instrumented.window.expected", tags,
                    expected, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.actual", tags,
                    actual, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.missing", tags,
                    missing, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.duplicates", tags,
                    duplicates, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.event.type.mismatches", tags,
                    typeMismatches, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.integrity.mismatches", tags,
                    integrityMismatches, AtomicLong::doubleValue);
            registry.gauge("audit.source.runtime.instrumented.window.pending", tags,
                    pending, AtomicLong::doubleValue);
        }

        private void update(
                long expectedValue,
                long actualValue,
                long missingValue,
                long duplicateValue,
                long typeMismatchValue,
                long integrityMismatchValue,
                long pendingValue
        ) {
            expected.set(expectedValue);
            actual.set(actualValue);
            missing.set(missingValue);
            duplicates.set(duplicateValue);
            typeMismatches.set(typeMismatchValue);
            integrityMismatches.set(integrityMismatchValue);
            pending.set(pendingValue);
        }

        private void reset() {
            update(0, 0, 0, 0, 0, 0, 0);
        }
    }
}
