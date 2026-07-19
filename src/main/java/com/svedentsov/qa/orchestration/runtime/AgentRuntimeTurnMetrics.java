package com.svedentsov.qa.orchestration.runtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Low-cardinality outcome and latency metrics for one interactive agent-runtime turn.
 *
 * <p>A terminated reactive stream is not treated as a successful task. The typed runtime
 * status is the only source of the {@code successful} tag, so timeouts, controlled stops and
 * budget exhaustion remain visible as non-success outcomes.</p>
 */
@Component
public class AgentRuntimeTurnMetrics {

    private static final AgentRuntimeTurnMetrics NOOP = new AgentRuntimeTurnMetrics(null);

    private final MeterRegistry meterRegistry;

    public static AgentRuntimeTurnMetrics noop() {
        return NOOP;
    }

    AgentRuntimeTurnMetrics() {
        this(null);
    }

    @Autowired
    public AgentRuntimeTurnMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void record(AgentRuntimeStatus status, boolean explicitSource, long durationNanos) {
        if (meterRegistry == null) {
            return;
        }
        AgentRuntimeStatus effectiveStatus = status == null ? AgentRuntimeStatus.FAILED : status;
        String sourceMode = explicitSource ? "explicit" : "implicit";
        String successful = Boolean.toString(effectiveStatus.successful());

        Counter.builder("agent_runtime_turns_total")
            .description("Interactive agent-runtime turns by typed terminal outcome")
            .tags(
                "status", effectiveStatus.name(),
                "successful", successful,
                "sourceMode", sourceMode
            )
            .register(meterRegistry)
            .increment();

        Timer.builder("agent_runtime_turn_duration")
            .description("Interactive agent-runtime turn duration by typed terminal outcome")
            .publishPercentileHistogram()
            .tags(
                "status", effectiveStatus.name(),
                "successful", successful,
                "sourceMode", sourceMode
            )
            .register(meterRegistry)
            .record(Duration.ofNanos(Math.max(0L, durationNanos)));
    }
}
