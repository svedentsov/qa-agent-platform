package com.svedentsov.qa.orchestration.runtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTurnMetricsTest {

    @Test
    void recordsTypedNonSuccessWithoutConflatingStreamTerminationWithSuccess() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AgentRuntimeTurnMetrics metrics = new AgentRuntimeTurnMetrics(registry);

        metrics.record(AgentRuntimeStatus.TIMEOUT, true, 25_000_000L);

        Counter counter = registry.find("agent_runtime_turns_total")
                .tags("status", "TIMEOUT", "successful", "false", "sourceMode", "explicit")
                .counter();
        Timer timer = registry.find("agent_runtime_turn_duration")
                .tags("status", "TIMEOUT", "successful", "false", "sourceMode", "explicit")
                .timer();

        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
        assertThat(timer).isNotNull();
        assertThat(timer.count()).isEqualTo(1L);
        assertThat(timer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS)).isEqualTo(25.0);
        assertThat(registry.find("agent_runtime_turns_total")
                .tags("successful", "true")
                .counter()).isNull();
    }

    @Test
    void nullStatusFailsClosed() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new AgentRuntimeTurnMetrics(registry).record(null, false, -1L);

        Counter counter = registry.find("agent_runtime_turns_total")
                .tags("status", "FAILED", "successful", "false", "sourceMode", "implicit")
                .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }
}
