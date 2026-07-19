package com.svedentsov.qa.orchestration.runtime.mode;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeModeMetricsCardinalityTest {

    @Test
    void fallbackAndDenialReasonNeverExposeFreeFormValues() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        AgentRuntimeModeMetrics metrics = new AgentRuntimeModeMetrics(meters);
        AgentRuntimeModeSpec mode = new AgentRuntimeModeRegistry().required(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        AgentRuntimeModeResolution resolution = new AgentRuntimeModeResolution(
                mode.id(), mode, AgentRuntimeModeSelectionSource.SYSTEM_DEFAULT,
                "unknown-mode", "arbitrary user supplied fallback reason", "fingerprint", true
        );

        metrics.recordSelected(resolution);
        metrics.recordDenied(mode, null, "arbitrary user supplied denial reason");

        assertThat(meters.get("agent_runtime_mode_selected_total").counter().getId().getTag("fallback"))
                .isEqualTo("yes");
        assertThat(meters.get("agent_runtime_mode_denied_total").counter().getId().getTag("reason"))
                .isEqualTo("other");
        assertThat(meters.getMeters()).noneMatch(meter -> meter.getId().getTags().stream()
                .anyMatch(tag -> tag.getValue().contains("user supplied")));
    }
}
