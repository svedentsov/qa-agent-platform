package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallAdapter;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimePlannerProviderPortContractTest {

    @Test
    void swappingModelPortPreservesPlannerDecisionContract() {
        String response = """
                {"type":"FINAL_ANSWER","target":null,"arguments":{"answer":"Risk is high.","usedEvidenceIds":[]},"rationale":"direct"}
                """;
        AgentRuntimePlannerModelPort first = (prompt, capability, state) ->
                Mono.just(new AgentRuntimePlannerModelResponse(response, 11, 7));
        AgentRuntimePlannerModelPort second = (prompt, capability, state) ->
                Mono.just(new AgentRuntimePlannerModelResponse(response, 11, 7));

        AgentRuntimeDecision firstDecision = planner(first).decide(state(List.of())).block();
        AgentRuntimeDecision secondDecision = planner(second).decide(state(List.of())).block();

        assertThat(firstDecision).isEqualTo(secondDecision);
        assertThat(firstDecision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(firstDecision.providerUsage().promptTokens()).isEqualTo(11);
    }

    @Test
    void threeRepairObservationsStopBeforeAnotherProviderCall() {
        AtomicInteger calls = new AtomicInteger();
        AgentRuntimePlannerModelPort port = (prompt, capability, state) -> {
            calls.incrementAndGet();
            return Mono.error(new AssertionError("provider must not be called"));
        };
        AgentRuntimeObservation repair = new AgentRuntimePlannerRepairException(
                "invalid planner output", Map.of("repairCode", "INVALID_JSON")).observation();

        AgentRuntimeDecision decision = planner(port).decide(state(List.of(repair, repair, repair))).block();

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
        assertThat(decision.rationale()).contains("лимит исправлений");
        assertThat(calls).hasValue(0);
    }

    private ModelNativeAgentRuntimePlanner planner(AgentRuntimePlannerModelPort port) {
        ObjectMapper mapper = new ObjectMapper();
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        return new ModelNativeAgentRuntimePlanner(
                port,
                new AgentRuntimeProviderToolCallAdapter(mapper),
                mapper,
                new JsonExtractorUtil(mapper),
                new DefaultAgentRuntimePlanner(),
                properties,
                AgentRuntimeModeMetrics.noop(),
                OrchestrationTelemetry.noop()
        );
    }

    private AgentRuntimeState state(List<AgentRuntimeObservation> observations) {
        return new AgentRuntimeState(
                new UniversalRequest("Assess release risk", null, null, null, null, null, null, null, null, null, null, null, null),
                new AgentContext(Map.of()),
                new AgentCapabilityCatalog(1, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"), List.of(), List.of()),
                observations,
                observations.size()
        );
    }
}
