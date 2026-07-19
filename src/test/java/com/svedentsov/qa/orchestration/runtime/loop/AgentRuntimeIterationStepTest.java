package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeIterationStepTest {

    @Test
    void pendingExecutionOutcomeIsCompletedByCompletionStepWithActualCallCount() {
        AgentRuntimeDecisionStep decisionStep = mock(AgentRuntimeDecisionStep.class);
        AgentRuntimeExecutionStep executionStep = mock(AgentRuntimeExecutionStep.class);
        AgentRuntimeEvidenceStep evidenceStep = mock(AgentRuntimeEvidenceStep.class);
        AgentRuntimeCompletionStep completionStep = mock(AgentRuntimeCompletionStep.class);
        AgentRuntimeControlCommandHandler control = mock(AgentRuntimeControlCommandHandler.class);
        AgentRuntimeRunJournal journal = mock(AgentRuntimeRunJournal.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeLoopTraceSupport trace = new AgentRuntimeLoopTraceSupport(
                properties, () -> Instant.parse("2026-07-12T00:00:00Z"));
        AgentRuntimeIterationStep step = new AgentRuntimeIterationStep(
                decisionStep, executionStep, evidenceStep, completionStep, control,
                journal, trace,
                new AgentRuntimeDeadlineGuard(() -> Instant.parse("2026-07-12T00:00:00Z")),
                properties);
        AgentRuntimeState state = new AgentRuntimeState(null, null, null, List.of(), 0);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("writer", Map.of(), "prepare");
        AgentRuntimeObservation pending = new AgentRuntimeObservation(
                "writer", AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "approval required", Map.of());
        AgentRuntimeState next = new AgentRuntimeState(null, null, null, List.of(pending), 1);
        AgentRuntimeResult result = new AgentRuntimeResult(
                "approval required", true, List.of(pending), List.of(),
                AgentRuntimeStatus.PENDING_APPROVAL,
                java.util.List.of());
        List<Map<String, Object>> events = new ArrayList<>();
        AgentRuntimeLoopCursor cursor = new AgentRuntimeLoopCursor(state, null, events, 2);

        when(control.handle(state, null, events))
                .thenReturn(new AgentRuntimeControlCommandHandler.ControlHandlingResult(state, null));
        when(decisionStep.decide(cursor)).thenReturn(Mono.just(
                new AgentRuntimeDecisionStep.Selected(state, decision, null)));
        when(executionStep.execute(any(AgentRuntimeLoopCursor.class), eq(decision), isNull(),
                eq(AgentRuntimeExecutionStep.Origin.FRESH)))
                .thenReturn(Mono.just(new AgentRuntimeExecutionStep.Outcome(next, 2, pending)));
        when(completionStep.pendingApproval(next, events, pending, 2)).thenReturn(Mono.just(result));

        StepVerifier.create(step.continueFrom(cursor)).expectNext(result).verifyComplete();

        verify(completionStep).pendingApproval(next, events, pending, 2);
    }
}
