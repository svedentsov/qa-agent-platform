package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeBootstrapState;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeBudgetFactory;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeStateFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeStateFactoryTest {

    @Test
    void buildsDeterministicStateBudgetDeadlineAndCapabilitySnapshot() {
        Instant now = Instant.parse("2026-07-11T10:15:30Z");
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeMaxDurationSeconds(30);
        properties.setRuntimeMaxIterations(7);
        properties.setRuntimeMaxAgentCalls(4);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                9, CapabilityProfile.AGENT, now, List.of(), List.of());
        UniversalRequest request = new UniversalRequest(
                "Assess risk", null, null, null, null, null, null, null, null, null, null, null, null);
        AgentContext context = new AgentContext(Map.of(
                "subagentBudget", Map.of("maxDurationMs", 1_500L)));
        when(snapshots.fresh(org.mockito.ArgumentMatchers.eq(request), org.mockito.ArgumentMatchers.any()))
                .thenReturn(catalog);
        AgentRuntimeStateFactory factory = new AgentRuntimeStateFactory(
                new AgentRuntimeBudgetFactory(properties), snapshots, () -> now);

        AgentRuntimeBootstrapState first = factory.create(request, context);
        AgentRuntimeBootstrapState replay = factory.create(request, context);

        assertThat(first.budget().maxDurationSeconds()).isEqualTo(2);
        assertThat(first.state().catalog()).isSameAs(catalog);
        assertThat(first.state().context().payload().get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY))
                .isEqualTo(first.budget());
        assertThat(first.deadline().expiresAt()).isEqualTo(now.plusSeconds(2));
        assertThat(replay.budget()).isEqualTo(first.budget());
        assertThat(replay.deadline()).isEqualTo(first.deadline());
    }
}
