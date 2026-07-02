package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeDelegationDepthTest {

    @Test
    void readsDepthFromNumberAndStringPayloadValues() {
        assertThat(AgentRuntimeDelegationDepth.fromPayload(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, 2
        ))).isEqualTo(2);
        assertThat(AgentRuntimeDelegationDepth.fromPayload(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, "3"
        ))).isEqualTo(3);
    }

    @Test
    void treatsMissingNegativeAndMalformedDepthAsZero() {
        assertThat(AgentRuntimeDelegationDepth.fromPayload(Map.of())).isZero();
        assertThat(AgentRuntimeDelegationDepth.fromPayload(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, -1
        ))).isZero();
        assertThat(AgentRuntimeDelegationDepth.fromPayload(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, "not-a-number"
        ))).isZero();
    }

    @Test
    void recognizesDelegatedRuntimeByFlagOrPositiveDepth() {
        assertThat(AgentRuntimeDelegationDepth.isDelegatedRuntime(state(Map.of(
                AgentSubtaskService.DELEGATED_RUNTIME_KEY, true
        )))).isTrue();
        assertThat(AgentRuntimeDelegationDepth.isDelegatedRuntime(state(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, "1"
        )))).isTrue();
        assertThat(AgentRuntimeDelegationDepth.isDelegatedRuntime(state(Map.of(
                AgentSubtaskService.DELEGATION_DEPTH_KEY, "bad"
        )))).isFalse();
    }

    private AgentRuntimeState state(Map<String, Object> payload) {
        return new AgentRuntimeState(
                new UniversalRequest(
                        "Parent query",
                        UUID.randomUUID(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        InteractionMode.AGENT
                ),
                new AgentContext(UUID.randomUUID(), "trace", payload),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
    }
}
