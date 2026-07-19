package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeApprovalObservationFactoryTest {

    @Test
    void recordsApprovalRequiredRuntimeModeMetric() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AgentRuntimeApprovalObservationFactory factory = new AgentRuntimeApprovalObservationFactory(
                null,
                new AgentRuntimeModeMetrics(meterRegistry),
                new SystemOrchestrationTimeSource(),
                new SystemOrchestrationIdSource()
        );
        AgentRuntimeModeSpec mode = new AgentRuntimeModeRegistry().required(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        AgentCapability capability = capability();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                capability.name(),
                Map.of("query", "create issue"),
                "needs approval"
        );

        AgentRuntimeObservation observation = factory.approvalRequiredObservation(
                capability,
                decision,
                state(mode, capability),
                UUID.randomUUID()
        ).block();

        assertThat(observation).isNotNull();
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
        assertThat(meterRegistry.get("agent_runtime_mode_approval_required_total")
                .tag("mode", AgentRuntimeModeRegistry.AGENT_DEFAULT)
                .tag("decision", AgentRuntimeDecisionType.CALL_AGENT.name())
                .tag("capabilityType", AgentCapabilityType.SYSTEM_AGENT.name())
                .counter()
                .count()).isEqualTo(1.0);
    }

    private AgentRuntimeState state(AgentRuntimeModeSpec mode, AgentCapability capability) {
        UniversalRequest request = new UniversalRequest(
                "Create a ticket",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                mode.compatibilityProfile(),
                Instant.now(),
                List.of(capability),
                List.of(),
                null,
                mode
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), catalog, List.of(), 0);
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "jira-ticket-creator",
                AgentCapabilityType.SYSTEM_AGENT,
                "Creates a ticket",
                CapabilityProfile.AGENT,
                true,
                false,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }
}
