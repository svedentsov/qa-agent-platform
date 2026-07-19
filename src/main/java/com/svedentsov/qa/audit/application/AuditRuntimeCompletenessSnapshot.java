package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, aggregate-only runtime completeness evidence. */
public record AuditRuntimeCompletenessSnapshot(
        Instant windowFrom,
        Instant matureThrough,
        Instant observedAt,
        boolean probeAvailable,
        int instrumentedEventTypes,
        int catalogEventTypes,
        Map<String, AuditRuntimeProducerCompleteness> producers
) {
    public AuditRuntimeCompletenessSnapshot {
        if (windowFrom == null || matureThrough == null || observedAt == null) {
            throw new IllegalArgumentException("Runtime completeness window timestamps are required");
        }
        if (windowFrom.isAfter(matureThrough) || matureThrough.isAfter(observedAt)) {
            throw new IllegalArgumentException("Runtime completeness window is invalid");
        }
        if (instrumentedEventTypes < 0 || catalogEventTypes < 1
                || instrumentedEventTypes > catalogEventTypes) {
            throw new IllegalArgumentException("Runtime completeness breadth is invalid");
        }
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> copy = new LinkedHashMap<>();
        Map<String, AuditRuntimeProducerCompleteness> source = producers == null ? Map.of() : producers;
        for (String producerId : AuditRuntimeExpectationCoverageRegistry.producers().keySet()) {
            AuditRuntimeProducerCompleteness value = source.get(producerId);
            if (value == null || !producerId.equals(value.producerId())) {
                throw new IllegalArgumentException("Missing runtime completeness producer: " + producerId);
            }
            copy.put(producerId, value);
        }
        if (copy.size() != source.size()) {
            throw new IllegalArgumentException("Unexpected runtime completeness producer present");
        }
        producers = Map.copyOf(copy);
    }

    public long expectedEvents() {
        return sum(AuditRuntimeProducerCompleteness::expectedEvents);
    }

    public long actualEvents() {
        return sum(AuditRuntimeProducerCompleteness::actualEvents);
    }

    public long missingEvents() {
        return sum(AuditRuntimeProducerCompleteness::missingEvents);
    }

    public long duplicateEvents() {
        return sum(AuditRuntimeProducerCompleteness::duplicateEvents);
    }

    public long eventTypeMismatches() {
        return sum(AuditRuntimeProducerCompleteness::eventTypeMismatches);
    }

    public long integrityMismatches() {
        return sum(AuditRuntimeProducerCompleteness::integrityMismatches);
    }

    public long pendingExpectations() {
        return sum(AuditRuntimeProducerCompleteness::pendingExpectations);
    }

    public long oldestViolationAgeSeconds() {
        return producers.values().stream()
                .mapToLong(AuditRuntimeProducerCompleteness::oldestViolationAgeSeconds)
                .max()
                .orElse(0L);
    }

    public boolean hasMeasuredViolation() {
        return producers.values().stream().anyMatch(AuditRuntimeProducerCompleteness::hasViolation);
    }

    public boolean hasMeasuredViolationExcept(String producerId) {
        return producers.values().stream()
                .filter(value -> !value.producerId().equals(producerId))
                .anyMatch(AuditRuntimeProducerCompleteness::hasViolation);
    }

    public boolean breadthComplete() {
        return instrumentedEventTypes == catalogEventTypes
                && AuditRuntimeExpectationCoverageRegistry.complete();
    }

    public static AuditRuntimeCompletenessSnapshot unavailable(Instant observedAt) {
        Instant instant = observedAt == null ? Instant.EPOCH : observedAt;
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet()
                .forEach(id -> producers.put(id, AuditRuntimeProducerCompleteness.empty(id)));
        return new AuditRuntimeCompletenessSnapshot(
                instant, instant, instant, false,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                producers
        );
    }

    private long sum(java.util.function.ToLongFunction<AuditRuntimeProducerCompleteness> extractor) {
        return producers.values().stream().mapToLong(extractor).sum();
    }
}
