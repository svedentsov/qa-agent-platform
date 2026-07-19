package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AgentRuntimeRecoverySnapshotBoundaryTest {

    @Test
    void iterationAndPendingDecisionCoordinatesAreAtomic() {
        AgentRuntimeNativeRunRecord run = mock(AgentRuntimeNativeRunRecord.class);
        AgentRuntimeState state = new AgentRuntimeState(null, null, null, List.of(), 2);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("agent", Map.of(), "resume");
        UUID toolCallId = UUID.randomUUID();

        assertThat(new AgentRuntimeRecoverySnapshot(
                run, state, 0, null, null, null, null).hasPendingDecision()).isFalse();
        assertThat(new AgentRuntimeRecoverySnapshot(
                run, state, 2, decision, toolCallId, "key", AgentRuntimeActionSafety.PURE_READ)
                .hasPendingDecision()).isTrue();
        assertInvalid(run, state, -1, null, null, null, null);
        assertInvalid(run, state, 3, null, null, null, null);
        assertInvalid(run, state, 0, null, null, "key", null);
        assertInvalid(run, state, 0, null, toolCallId, null, null);
        assertInvalid(run, state, 0, decision, null, "key", null);
        assertInvalid(run, state, 0, decision, toolCallId, null, null);
        assertInvalid(run, state, 0, null, null, null, AgentRuntimeActionSafety.PURE_READ);
    }

    private void assertInvalid(
            AgentRuntimeNativeRunRecord run,
            AgentRuntimeState state,
            int count,
            AgentRuntimeDecision decision,
            UUID toolCallId,
            String key,
            AgentRuntimeActionSafety safety
    ) {
        assertThatThrownBy(() -> new AgentRuntimeRecoverySnapshot(
                run, state, count, decision, toolCallId, key, safety))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
