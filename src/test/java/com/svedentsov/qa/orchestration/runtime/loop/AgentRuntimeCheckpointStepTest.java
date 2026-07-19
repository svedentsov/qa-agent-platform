package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeCheckpointStepTest {

    @Test
    void explicitlyDisabledJournalIsAnIdentityBoundary() {
        AgentRuntimeCheckpointStep step = new AgentRuntimeCheckpointStep(
                null, new AgentWorkflowProperties());
        AgentRuntimeState state = new AgentRuntimeState(null, null, null, List.of(), 0);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of(), "read");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of());
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done", false, List.of(observation), List.of(), AgentRuntimeStatus.COMPLETED,
                java.util.List.of());

        StepVerifier.create(step.begin(state)).expectNext(state).verifyComplete();
        StepVerifier.create(step.decision(null, decision, 0)).verifyComplete();
        StepVerifier.create(step.observation(null, decision, observation, 0, 1))
                .expectNext(observation).verifyComplete();
        StepVerifier.create(step.complete(null, result)).expectNext(result).verifyComplete();
    }

    @Test
    void terminalPersistenceTimeoutFailsClosed() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeTerminalPersistenceGraceMillis(5);
        AgentRuntimeCheckpointStep step = new AgentRuntimeCheckpointStep(transcript, properties);
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "timed out", true, List.of(), List.of(), AgentRuntimeStatus.TIMEOUT,
                java.util.List.of());
        when(transcript.complete(correlation, result)).thenReturn(Mono.never());

        StepVerifier.create(step.completeAfterDeadline(correlation, result))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                    assertThat(((AgentRuntimeTranscriptException) error).code())
                            .isEqualTo(AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE);
                })
                .verify(Duration.ofSeconds(1));
    }

    private AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.fromString(
                                "76000000-0000-0000-0000-000000000001")),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.fromString(
                                "76000000-0000-0000-0000-000000000002")),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.fromString(
                                "76000000-0000-0000-0000-000000000003"))),
                new AgentRuntimeCorrelationIds.TaskId(UUID.fromString(
                        "76000000-0000-0000-0000-000000000004")),
                new AgentRuntimeCorrelationIds.RunId(UUID.fromString(
                        "76000000-0000-0000-0000-000000000005")),
                null,
                null);
    }
}
