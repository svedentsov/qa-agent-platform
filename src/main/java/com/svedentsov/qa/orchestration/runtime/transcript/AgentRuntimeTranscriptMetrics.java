package com.svedentsov.qa.orchestration.runtime.transcript;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Low-cardinality durability/recovery telemetry; payload and coordinates are never metric tags.
 */
@Component
public class AgentRuntimeTranscriptMetrics {

    private final MeterRegistry registry;

    AgentRuntimeTranscriptMetrics() {
        this(null);
    }

    @Autowired
    public AgentRuntimeTranscriptMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordRecovery(AgentRuntimeRecoveryOutcome outcome) {
        if (registry == null || outcome == null) {
            return;
        }
        Counter.builder("agent_runtime_native_recovery_total")
            .description("Durable native transcript recovery outcomes")
            .tags(
                "status", outcome.durableStatus().name(),
                "failureCode", outcome.failureCode() == null ? "NONE" : outcome.failureCode().name()
            )
            .register(registry)
            .increment();
    }

    public void recordFailure(AgentRuntimeTranscriptFailureCode failureCode) {
        if (registry == null) {
            return;
        }
        Counter.builder("agent_runtime_native_transcript_failures_total")
            .description("Fail-closed native transcript boundary failures")
            .tag("failureCode", failureCode == null ? "UNKNOWN" : failureCode.name())
            .register(registry)
            .increment();
    }

    public void recordRetention(long deleted) {
        if (registry == null || deleted <= 0) {
            return;
        }
        Counter.builder("agent_runtime_native_transcript_retained_deletions_total")
            .description("Terminal native runs removed by bounded retention")
            .register(registry)
            .increment(deleted);
    }
}
