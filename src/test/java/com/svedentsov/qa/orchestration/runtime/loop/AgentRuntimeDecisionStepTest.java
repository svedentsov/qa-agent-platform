package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeDecisionStepTest {
    private static final Instant NOW = Instant.parse("2026-07-12T00:00:00Z");

    @Test
    void executableDecisionUsesInjectedToolCallId() {
        AgentRuntimePlanner planner = mock(AgentRuntimePlanner.class);
        OrderedAgentRuntimeDecisionPolicy policy = mock(OrderedAgentRuntimeDecisionPolicy.class);
        AgentRuntimeTranscriptSanitizer sanitizer = mock(AgentRuntimeTranscriptSanitizer.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        AgentRuntimeLoopTraceSupport trace = new AgentRuntimeLoopTraceSupport(properties, () -> NOW);
        UUID toolCallId = UUID.fromString("71000000-0000-0000-0000-000000000008");
        AgentRuntimeDecisionStep step = new AgentRuntimeDecisionStep(
                planner, policy, sanitizer, trace, new AgentRuntimeDeadlineGuard(() -> NOW),
                new AgentRuntimeEvidenceStep(null, properties), properties, namespace -> toolCallId);
        AgentRuntimeState state = state();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "risk"), "read evidence");

        when(sanitizer.sanitize(state)).thenReturn(new AgentRuntimeTranscriptSanitizer.SanitizationResult(
                state, false, List.of(), 0, 0));
        when(policy.prePlannerDecision(state)).thenReturn(Optional.empty());
        when(planner.decide(state)).thenReturn(Mono.just(decision));
        when(policy.enforce(decision, state)).thenReturn(decision);

        StepVerifier.create(step.decide(new AgentRuntimeLoopCursor(state, null, new ArrayList<>(), 0)))
                .assertNext(resolution -> {
                    AgentRuntimeDecisionStep.Selected selected =
                            (AgentRuntimeDecisionStep.Selected) resolution;
                    assertThat(selected.decision()).isEqualTo(decision);
                    assertThat(selected.correlation().toolCallId()).isEqualTo(toolCallId);
                    assertThat(selected.correlation().withoutToolCallId())
                            .isEqualTo(AgentRuntimeCorrelationIds.from(state.context()));
                })
                .verifyComplete();
    }

    private AgentRuntimeState state() {
        UUID session = UUID.fromString("71000000-0000-0000-0000-000000000001");
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(session),
                        new AgentRuntimeCorrelationIds.BranchId(
                                UUID.fromString("71000000-0000-0000-0000-000000000002")),
                        new AgentRuntimeCorrelationIds.TurnId(
                                UUID.fromString("71000000-0000-0000-0000-000000000003"))),
                new AgentRuntimeCorrelationIds.TaskId(
                        UUID.fromString("71000000-0000-0000-0000-000000000004")),
                new AgentRuntimeCorrelationIds.RunId(
                        UUID.fromString("71000000-0000-0000-0000-000000000005")),
                null,
                null);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, NOW, List.of(), List.of());
        return new AgentRuntimeState(
                null,
                new AgentContext(session, null, Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                catalog,
                List.of(),
                0);
    }
}
