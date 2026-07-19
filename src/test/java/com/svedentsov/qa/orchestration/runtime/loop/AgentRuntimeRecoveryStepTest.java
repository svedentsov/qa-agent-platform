package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeActionSafety;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunRecord;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeRecoveryStepTest {
    private static final Instant NOW = Instant.parse("2026-07-12T00:00:00Z");

    @Test
    void pendingSideEffectIsNeverReplayed() {
        Fixture fixture = fixture();
        AgentRuntimeNativeRunRecord run = run();
        AgentRuntimeState state = state(run, 0, List.of());
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("writer", Map.of(), "write");
        AgentRuntimeRecoverySnapshot snapshot = new AgentRuntimeRecoverySnapshot(
                run, state, 0, decision, toolCallId(), "idem", AgentRuntimeActionSafety.SIDE_EFFECT);

        StepVerifier.create(fixture.step.execute(snapshot, run.taskId(), new ArrayList<>()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                    assertThat(((AgentRuntimeTranscriptException) error).code())
                            .isEqualTo(AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED);
                })
                .verify();

        verify(fixture.execution, never()).execute(any(), any(), any(), any());
        verify(fixture.journal, never()).complete(any(), any());
    }

    @Test
    void pendingReadUsesPersistedToolCallAndThenSharedIteration() {
        Fixture fixture = fixture();
        AgentRuntimeNativeRunRecord run = run();
        AgentRuntimeState state = state(run, 0, List.of());
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "risk"), "read");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "evidence", Map.of());
        AgentRuntimeState next = state(run, 1, List.of(observation));
        AgentRuntimeExecutionStep.Outcome executed =
                new AgentRuntimeExecutionStep.Outcome(next, 1, observation);
        AgentRuntimeResult terminal = new AgentRuntimeResult(
                "done", false, List.of(observation), List.of(), AgentRuntimeStatus.COMPLETED,
                java.util.List.of());
        AgentRuntimeRecoverySnapshot snapshot = new AgentRuntimeRecoverySnapshot(
                run, state, 0, decision, toolCallId(), "idem", AgentRuntimeActionSafety.IDEMPOTENT_READ);
        when(fixture.execution.execute(
                any(AgentRuntimeLoopCursor.class), eq(decision),
                any(AgentRuntimeCorrelationIds.class), eq(AgentRuntimeExecutionStep.Origin.RECOVERY)))
                .thenReturn(Mono.just(executed));
        when(fixture.iteration.continueFrom(any(AgentRuntimeLoopCursor.class)))
                .thenReturn(Mono.just(terminal));
        when(fixture.journal.complete(run.correlation(), terminal)).thenReturn(Mono.just(terminal));

        StepVerifier.create(fixture.step.execute(snapshot, run.taskId(), new ArrayList<>()))
                .expectNext(terminal)
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeCorrelationIds> correlation =
                ArgumentCaptor.forClass(AgentRuntimeCorrelationIds.class);
        verify(fixture.execution).execute(
                any(AgentRuntimeLoopCursor.class), eq(decision), correlation.capture(),
                eq(AgentRuntimeExecutionStep.Origin.RECOVERY));
        assertThat(correlation.getValue().toolCallId()).isEqualTo(toolCallId());
        verify(fixture.iteration).continueFrom(any(AgentRuntimeLoopCursor.class));
    }

    private Fixture fixture() {
        AgentRuntimeIterationStep iteration = mock(AgentRuntimeIterationStep.class);
        AgentRuntimeExecutionStep execution = mock(AgentRuntimeExecutionStep.class);
        AgentRuntimeRunJournal journal = mock(AgentRuntimeRunJournal.class);
        AgentRuntimeCompletionStep completion = mock(AgentRuntimeCompletionStep.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeMaxDurationSeconds(60);
        AgentRuntimeRecoveryStep step = new AgentRuntimeRecoveryStep(
                iteration, execution, journal, completion,
                new AgentRuntimeDeadlineGuard(() -> NOW), properties);
        return new Fixture(step, iteration, execution, journal);
    }

    private AgentRuntimeState state(
            AgentRuntimeNativeRunRecord run,
            int iteration,
            List<AgentRuntimeObservation> observations
    ) {
        return new AgentRuntimeState(
                null,
                new AgentContext(run.sessionId(), null,
                        Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, run.correlation())),
                null,
                observations,
                iteration);
    }

    private AgentRuntimeNativeRunRecord run() {
        return new AgentRuntimeNativeRunRecord(
                UUID.fromString("73000000-0000-0000-0000-000000000005"),
                UUID.fromString("73000000-0000-0000-0000-000000000001"),
                UUID.fromString("73000000-0000-0000-0000-000000000002"),
                UUID.fromString("73000000-0000-0000-0000-000000000003"),
                UUID.fromString("73000000-0000-0000-0000-000000000004"),
                AgentRuntimeNativeRunStatus.RESUME_PENDING,
                "AGENT", "fingerprint", "{}", "hash",
                2, 0, 0, null, null, null, null, null,
                NOW, NOW, null, 1);
    }

    private UUID toolCallId() {
        return UUID.fromString("73000000-0000-0000-0000-000000000006");
    }

    private record Fixture(
            AgentRuntimeRecoveryStep step,
            AgentRuntimeIterationStep iteration,
            AgentRuntimeExecutionStep execution,
            AgentRuntimeRunJournal journal
    ) {
    }
}
