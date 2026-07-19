package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Bounded-cardinality metrics for the native runtime Audit projection. */
@Component
public class AgentRuntimeAuditProjectionMetrics {

    private final Counter projectedSources;
    private final Counter projectedEvents;
    private final Counter failures;

    public AgentRuntimeAuditProjectionMetrics(MeterRegistry registry) {
        projectedSources = registry.counter("audit.agent.runtime.projection.sources");
        projectedEvents = registry.counter("audit.agent.runtime.projection.events");
        failures = registry.counter("audit.agent.runtime.projection.failures");
    }

    void projected(AgentRuntimeAuditProjector.ProjectionResult result) {
        projectedSources.increment(Math.max(0L, result.sourceRecords()));
        projectedEvents.increment(Math.max(0L, result.canonicalEvents()));
    }

    void failed() {
        failures.increment();
    }
}
