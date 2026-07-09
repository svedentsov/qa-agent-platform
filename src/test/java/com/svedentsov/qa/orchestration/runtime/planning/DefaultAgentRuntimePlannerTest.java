package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultAgentRuntimePlannerTest {

    private final DefaultAgentRuntimePlanner planner = new DefaultAgentRuntimePlanner();

    @Test
    void returnsControlledStopForCompleteState() {
        AgentRuntimeState state = state("call root-cause-analyzer for this task");

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.rationale()).contains("не выбирает действие");
                })
                .verifyComplete();
    }

    @Test
    void returnsControlledStopForObservedStateWithoutFinalizingLocally() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "Runtime observation summary",
                Map.of()
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request("summarize the observation"),
                new AgentContext(Map.of("query", "summarize the observation")),
                catalog(),
                List.of(observation),
                1
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP))
                .verifyComplete();
    }

    @Test
    void returnsIncompleteStateFallbackForMissingRequest() {
        StepVerifier.create(planner.decide(null))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.rationale()).contains("неполное");
                })
                .verifyComplete();
    }

    private AgentRuntimeState state(String query) {
        return new AgentRuntimeState(
                request(query),
                new AgentContext(Map.of("query", query)),
                catalog(),
                List.of(),
                0
        );
    }

    private UniversalRequest request(String query) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
    }

    private AgentCapabilityCatalog catalog() {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(),
                List.of()
        );
    }
}

