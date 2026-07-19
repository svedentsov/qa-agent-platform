package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeActionSafety;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunRecord;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeLoopReplayParityTest {
    private static final Instant NOW = Instant.parse("2026-07-12T00:00:00Z");
    private static final UUID SESSION = UUID.fromString("74000000-0000-0000-0000-000000000001");
    private static final UUID BRANCH = UUID.fromString("74000000-0000-0000-0000-000000000002");
    private static final UUID TURN = UUID.fromString("74000000-0000-0000-0000-000000000003");
    private static final UUID TASK = UUID.fromString("74000000-0000-0000-0000-000000000004");
    private static final UUID RUN = UUID.fromString("74000000-0000-0000-0000-000000000005");
    private static final UUID TOOL = UUID.fromString("74000000-0000-0000-0000-000000000006");

    @Test
    void uninterruptedAndRecoveredReadProduceTheSameOutcomeWithoutDuplicateExecution() {
        Harness uninterrupted = harness();
        AgentRuntimeResult direct = uninterrupted.run.execute(
                initialState(), TASK, new ArrayList<>()).block();

        Harness recovered = harness();
        AgentRuntimeRecoverySnapshot snapshot = new AgentRuntimeRecoverySnapshot(
                nativeRun(),
                initialState(),
                0,
                readDecision(),
                TOOL,
                "read-idempotency-key",
                AgentRuntimeActionSafety.IDEMPOTENT_READ
        );
        AgentRuntimeResult resumed = recovered.recovery.execute(
                snapshot, TASK, new ArrayList<>()).block();

        assertThat(resumed.status()).isEqualTo(direct.status());
        assertThat(resumed.finalAnswer()).isEqualTo(direct.finalAnswer());
        assertThat(resumed.observations()).isEqualTo(direct.observations());
        assertThat(resumed.usedEvidenceIds()).isEqualTo(direct.usedEvidenceIds());
        assertThat(uninterrupted.executedToolCallIds).containsExactly(TOOL);
        assertThat(recovered.executedToolCallIds).containsExactly(TOOL);
    }

    private Harness harness() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        properties.setRuntimeMaxIterations(4);
        properties.setRuntimeMaxAgentCalls(2);
        properties.setRuntimeMaxDurationSeconds(60);
        AgentRuntimeLoopTraceSupport trace = new AgentRuntimeLoopTraceSupport(properties, () -> NOW);
        AgentRuntimeDeadlineGuard deadline = new AgentRuntimeDeadlineGuard(() -> NOW);
        AgentRuntimeRunJournal journal = identityJournal();
        AgentRuntimeEvidenceStep evidence = new AgentRuntimeEvidenceStep(
                (AgentRuntimeGroundedEvidenceCoordinator) null, properties);
        AgentRuntimeCompletionStep completion = new AgentRuntimeCompletionStep(trace, properties);
        AgentRuntimeControlInbox inbox = mock(AgentRuntimeControlInbox.class);
        when(inbox.drain(any(), any())).thenReturn(List.of());
        AgentRuntimeControlCommandHandler control = new AgentRuntimeControlCommandHandler(inbox, trace);

        AgentRuntimePlanner planner = mock(AgentRuntimePlanner.class);
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            return Mono.just(state.iteration() == 0
                    ? readDecision()
                    : AgentRuntimeDecision.finalAnswer("verified answer"));
        });
        OrderedAgentRuntimeDecisionPolicy policy = mock(OrderedAgentRuntimeDecisionPolicy.class);
        when(policy.prePlannerDecision(any())).thenReturn(Optional.empty());
        when(policy.enforce(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        AgentRuntimeTranscriptSanitizer sanitizer = mock(AgentRuntimeTranscriptSanitizer.class);
        when(sanitizer.sanitize(any())).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            return new AgentRuntimeTranscriptSanitizer.SanitizationResult(
                    state, false, List.of(), state.observations().size(), state.observations().size());
        });
        AgentRuntimeDecisionStep decision = new AgentRuntimeDecisionStep(
                planner, policy, sanitizer, trace, deadline, evidence, properties, namespace -> TOOL);

        List<UUID> executed = new CopyOnWriteArrayList<>();
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        when(engine.execute(any(), any(AgentRuntimeState.class), any())).thenAnswer(invocation -> {
            AgentRuntimeState executionState = invocation.getArgument(1);
            executed.add(AgentRuntimeCorrelationIds.from(executionState.context()).toolCallId());
            return Mono.just(observation());
        });
        AgentRuntimeExecutionStep execution = new AgentRuntimeExecutionStep(
                engine, evidence, journal, trace, deadline);
        AgentRuntimeIterationStep iteration = new AgentRuntimeIterationStep(
                decision, execution, evidence, completion, control, journal, trace, deadline, properties);
        AgentRuntimeRunStep run = new AgentRuntimeRunStep(
                iteration, journal, completion, trace, deadline, properties);
        AgentRuntimeRecoveryStep recovery = new AgentRuntimeRecoveryStep(
                iteration, execution, journal, completion, deadline, properties);
        return new Harness(run, recovery, executed);
    }

    private AgentRuntimeRunJournal identityJournal() {
        AgentRuntimeRunJournal journal = mock(AgentRuntimeRunJournal.class);
        when(journal.begin(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(journal.decision(any(), any(), anyInt())).thenReturn(Mono.empty());
        when(journal.observation(any(), any(), any(), anyInt(), anyInt()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(2)));
        when(journal.plannerFailure(any(), any(), anyInt()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(1)));
        when(journal.complete(any(), any()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(1)));
        when(journal.completeAfterDeadline(any(), any()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(1)));
        return journal;
    }

    private AgentRuntimeState initialState() {
        AgentRuntimeCorrelationIds correlation = nativeRun().correlation();
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, NOW, List.of(), List.of());
        return new AgentRuntimeState(
                null,
                new AgentContext(SESSION, null, Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                catalog,
                List.of(),
                0);
    }

    private AgentRuntimeNativeRunRecord nativeRun() {
        return new AgentRuntimeNativeRunRecord(
                RUN, SESSION, BRANCH, TURN, TASK,
                AgentRuntimeNativeRunStatus.RESUME_PENDING,
                "AGENT", "fingerprint", "{}", "hash",
                2, 0, 0, null, null, null, null, null,
                NOW, NOW, null, 1);
    }

    private AgentRuntimeDecision readDecision() {
        return AgentRuntimeDecision.callRag(Map.of("query", "release risk"), "read evidence");
    }

    private AgentRuntimeObservation observation() {
        return new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS,
                "trusted release evidence", Map.of("source", "fixture"));
    }

    private record Harness(
            AgentRuntimeRunStep run,
            AgentRuntimeRecoveryStep recovery,
            List<UUID> executedToolCallIds
    ) {
    }
}
