package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledExecutionModeResolverTest {

    private final ScheduledExecutionModeResolver resolver = new ScheduledExecutionModeResolver();

    @Test
    void defaultsToAgent() {
        assertThat(resolver.resolve(Map.of())).isEqualTo(ScheduledExecutionMode.AGENT);
    }

    @Test
    void parsesExplicitMode() {
        assertThat(resolver.resolve(Map.of("executionMode", "no-agent"))).isEqualTo(ScheduledExecutionMode.NO_AGENT);
        assertThat(resolver.resolve(Map.of("executionMode", "GATED_AGENT"))).isEqualTo(ScheduledExecutionMode.GATED_AGENT);
    }

    @Test
    void supportsLegacyFlags() {
        assertThat(resolver.resolve(Map.of("noAgent", true))).isEqualTo(ScheduledExecutionMode.NO_AGENT);
        assertThat(resolver.resolve(Map.of("gatedAgent", "true"))).isEqualTo(ScheduledExecutionMode.GATED_AGENT);
    }

    @Test
    void rejectsUnknownMode() {
        assertThatThrownBy(() -> resolver.resolve(Map.of("executionMode", "unknown")))
                .isInstanceOf(ScheduledExecutionModeException.class)
                .extracting(error -> ((ScheduledExecutionModeException) error).failureType())
                .isEqualTo(ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_INVALID);
    }

    @Test
    void rejectsConflictingFlags() {
        assertThatThrownBy(() -> resolver.resolve(Map.of("noAgent", true, "gatedAgent", true)))
                .isInstanceOf(ScheduledExecutionModeException.class)
                .extracting(error -> ((ScheduledExecutionModeException) error).failureType())
                .isEqualTo(ScheduledAgentRuntimeFailureTypes.SCHEDULED_EXECUTION_MODE_CONFLICT);
    }
}
