package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeExecutionStepTest {
    private static final Instant NOW = Instant.parse("2026-07-12T00:00:00Z");

    @Test
    void decisionExecutionEvidenceAndObservationUseOneOrderedPath() {
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeEvidenceStep evidence = mock(AgentRuntimeEvidenceStep.class);
        AgentRuntimeRunJournal journal = mock(AgentRuntimeRunJournal.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        AgentRuntimeExecutionStep step = new AgentRuntimeExecutionStep(
                engine, evidence, journal,
                new AgentRuntimeLoopTraceSupport(properties, () -> NOW),
                new AgentRuntimeDeadlineGuard(() -> NOW));
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState state = state(correlation.withoutToolCallId());
        UUID taskId = correlation.taskId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "risk"), "read");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "evidence", Map.of());

        when(evidence.prepare(eq(decision), any(AgentRuntimeState.class), eq(correlation)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(journal.decision(correlation, decision, 0)).thenReturn(Mono.empty());
        when(engine.execute(eq(decision), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));
        when(evidence.persist(
                eq(decision), any(AgentRuntimeState.class), eq(observation), eq(correlation), eq(0)))
                .thenReturn(Mono.just(observation));
        when(journal.observation(correlation, decision, observation, 0, 1))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(step.execute(
                        new AgentRuntimeLoopCursor(state, taskId, new ArrayList<>(), 0),
                        decision, correlation, AgentRuntimeExecutionStep.Origin.FRESH))
                .assertNext(outcome -> {
                    assertThat(outcome.agentCalls()).isEqualTo(1);
                    assertThat(outcome.state().iteration()).isEqualTo(1);
                    assertThat(outcome.state().observations()).containsExactly(observation);
                })
                .verifyComplete();

        InOrder ordered = inOrder(evidence, journal, engine);
        ordered.verify(evidence).prepare(eq(decision), any(AgentRuntimeState.class), eq(correlation));
        ordered.verify(journal).decision(correlation, decision, 0);
        ArgumentCaptor<AgentRuntimeState> executionState = ArgumentCaptor.forClass(AgentRuntimeState.class);
        ordered.verify(engine).execute(eq(decision), executionState.capture(), eq(taskId));
        ordered.verify(evidence).persist(decision, executionState.getValue(), observation, correlation, 0);
        ordered.verify(journal).observation(correlation, decision, observation, 0, 1);
        assertThat(AgentRuntimeCorrelationIds.from(executionState.getValue().context()).toolCallId())
                .isEqualTo(correlation.toolCallId());
    }

    @Test
    void emptyCapabilityResultBecomesCheckpointedFailureObservation() {
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeEvidenceStep evidence = mock(AgentRuntimeEvidenceStep.class);
        AgentRuntimeRunJournal journal = mock(AgentRuntimeRunJournal.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        AgentRuntimeExecutionStep step = new AgentRuntimeExecutionStep(
                engine, evidence, journal,
                new AgentRuntimeLoopTraceSupport(properties, () -> NOW),
                new AgentRuntimeDeadlineGuard(() -> NOW));
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeState state = state(correlation.withoutToolCallId());
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of(), "read");

        when(evidence.prepare(eq(decision), any(), eq(correlation)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(journal.decision(correlation, decision, 0)).thenReturn(Mono.empty());
        when(engine.execute(eq(decision), any(), eq(correlation.taskId()))).thenReturn(Mono.empty());
        when(evidence.persist(eq(decision), any(), any(), eq(correlation), eq(0)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(2)));
        when(journal.observation(eq(correlation), eq(decision), any(), eq(0), eq(1)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(2)));

        StepVerifier.create(step.execute(
                        new AgentRuntimeLoopCursor(state, correlation.taskId(), new ArrayList<>(), 0),
                        decision, correlation, AgentRuntimeExecutionStep.Origin.FRESH))
                .assertNext(outcome -> {
                    assertThat(outcome.observation().status())
                            .isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(outcome.observation().details()).containsEntry("executionFailure", true);
                })
                .verifyComplete();
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation) {
        return new AgentRuntimeState(
                null,
                new AgentContext(correlation.sessionId(), null,
                        Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                null,
                List.of(),
                0);
    }

    private AgentRuntimeCorrelationIds correlation() {
        AgentRuntimeCorrelationIds base = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(
                                UUID.fromString("72000000-0000-0000-0000-000000000001")),
                        new AgentRuntimeCorrelationIds.BranchId(
                                UUID.fromString("72000000-0000-0000-0000-000000000002")),
                        new AgentRuntimeCorrelationIds.TurnId(
                                UUID.fromString("72000000-0000-0000-0000-000000000003"))),
                new AgentRuntimeCorrelationIds.TaskId(
                        UUID.fromString("72000000-0000-0000-0000-000000000004")),
                new AgentRuntimeCorrelationIds.RunId(
                        UUID.fromString("72000000-0000-0000-0000-000000000005")),
                null,
                null);
        return base.withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(
                UUID.fromString("72000000-0000-0000-0000-000000000006")));
    }
}
