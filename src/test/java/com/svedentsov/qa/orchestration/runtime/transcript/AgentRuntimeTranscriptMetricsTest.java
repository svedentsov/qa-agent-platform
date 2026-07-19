package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTranscriptMetricsTest {

    @Test
    void nullRegistryAndNullInputsAreNoOps() {
        AgentRuntimeTranscriptMetrics metrics = new AgentRuntimeTranscriptMetrics();

        metrics.recordRecovery(null);
        metrics.recordFailure(null);
        metrics.recordRetention(0);
        metrics.recordRetention(-1);
    }

    @Test
    void recordsEveryLowCardinalityOutcomeWithoutCoordinates() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AgentRuntimeTranscriptMetrics metrics = new AgentRuntimeTranscriptMetrics(registry);
        UUID runId = UUID.randomUUID();

        metrics.recordRecovery(AgentRuntimeRecoveryOutcome.resumed(runId, AgentRuntimeStatus.COMPLETED));
        metrics.recordRecovery(AgentRuntimeRecoveryOutcome.manual(
                runId, AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED));
        metrics.recordFailure(null);
        metrics.recordFailure(AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
        metrics.recordRetention(3);

        assertThat(registry.get("agent_runtime_native_recovery_total").counters())
                .hasSize(2)
                .allSatisfy(counter -> assertThat(counter.count()).isEqualTo(1));
        assertThat(registry.get("agent_runtime_native_transcript_failures_total").counters())
                .hasSize(2);
        assertThat(registry.get("agent_runtime_native_transcript_retained_deletions_total")
                .counter().count()).isEqualTo(3);
    }

    @Test
    void zeroRetentionAndNullOutcomeDoNotCreateMetersWithRegistry() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AgentRuntimeTranscriptMetrics metrics = new AgentRuntimeTranscriptMetrics(registry);

        metrics.recordRecovery(null);
        metrics.recordRetention(0);

        assertThat(registry.getMeters()).isEmpty();
    }
}
