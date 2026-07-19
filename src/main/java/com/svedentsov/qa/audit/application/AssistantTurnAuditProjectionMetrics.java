package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Bounded-cardinality metrics for assistant failure Audit projection. */
@Component
public class AssistantTurnAuditProjectionMetrics {

    private final Counter projectedSources;
    private final Counter projectedEvents;
    private final Counter failures;

    public AssistantTurnAuditProjectionMetrics(MeterRegistry registry) {
        projectedSources = registry.counter("audit.assistant.turn.projection.sources");
        projectedEvents = registry.counter("audit.assistant.turn.projection.events");
        failures = registry.counter("audit.assistant.turn.projection.failures");
    }

    void projected(AssistantTurnAuditProjector.ProjectionResult result) {
        projectedSources.increment(Math.max(0L, result.sourceRecords()));
        projectedEvents.increment(Math.max(0L, result.canonicalEvents()));
    }

    void failed() {
        failures.increment();
    }
}
