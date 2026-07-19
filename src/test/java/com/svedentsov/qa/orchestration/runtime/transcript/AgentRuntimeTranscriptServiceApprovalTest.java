package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptServiceApprovalTest {

    @Test
    void rejectedApprovalClosesExactPendingToolCheckpointAsControlledStop() {
        Dependencies dependencies = dependencies();
        AgentRuntimeCorrelationIds correlation = correlation(true);
        AgentRuntimeNativeEventRecord terminal = event(
                correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                AgentRuntimeStatus.CONTROLLED_STOP.name()
        );
        when(dependencies.repository().completePendingApprovalRun(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.CONTROLLED_STOP),
                anyString(),
                eq(AgentRuntimeStatus.CONTROLLED_STOP.name()),
                anyString()
        )).thenReturn(Mono.just(terminal));

        StepVerifier.create(dependencies.service().completeRejectedAction(
                        correlation,
                        "approval rejected"
                ))
                .verifyComplete();

        verify(dependencies.repository()).completePendingApprovalRun(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.CONTROLLED_STOP),
                eq("approval rejected"),
                eq(AgentRuntimeStatus.CONTROLLED_STOP.name()),
                anyString()
        );
        verify(dependencies.repository(), never()).completeRun(
                eq(correlation.withoutToolCallId()),
                eq(AgentRuntimeNativeRunStatus.CONTROLLED_STOP),
                anyString(),
                anyString(),
                anyString()
        );
    }

    @Test
    void repeatedApprovalTerminalizationValidatesSameCorrelationAndOutcome() {
        Dependencies dependencies = dependencies();
        AgentRuntimeCorrelationIds correlation = correlation(true);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "completed",
                Map.of()
        );
        AgentRuntimeNativeRunRecord completed = run(
                correlation,
                AgentRuntimeNativeRunStatus.COMPLETED
        );
        AgentRuntimeNativeEventRecord pending = event(
                correlation,
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                AgentRuntimeObservation.Status.PENDING_APPROVAL.name()
        );
        AgentRuntimeNativeEventRecord terminal = event(
                correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                AgentRuntimeNativeRunStatus.COMPLETED.name()
        );

        when(dependencies.repository().completePendingApprovalRun(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.COMPLETED),
                eq("completed"),
                eq(null),
                anyString()
        )).thenReturn(Mono.empty());
        when(dependencies.repository().findRun(correlation.runId())).thenReturn(Mono.just(completed));
        when(dependencies.repository().findToolEvent(
                correlation.runId(),
                correlation.toolCallId(),
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
        )).thenReturn(Mono.just(pending));
        when(dependencies.repository().findEvents(correlation.runId())).thenReturn(Flux.just(pending, terminal));

        StepVerifier.create(dependencies.service().completeApprovedAction(correlation, execution))
                .assertNext(value -> assertThat(value).isSameAs(execution))
                .verifyComplete();
    }

    @Test
    void approvalCompletionWithoutToolCoordinateFailsBeforeRepositoryMutation() {
        Dependencies dependencies = dependencies();
        AgentRuntimeCorrelationIds correlation = correlation(false);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "completed",
                Map.of()
        );

        StepVerifier.create(dependencies.service().completeApprovedAction(correlation, execution))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentRuntimeTranscriptException.class)
                        .hasMessageContaining("tool-call correlation"))
                .verify();

        verify(dependencies.repository(), never()).completePendingApprovalRun(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.COMPLETED),
                anyString(),
                eq(null),
                anyString()
        );
    }

    @Test
    void sameRunIdWithDifferentImmutableCoordinatesIsNotAnIdempotentReplay() {
        Dependencies dependencies = dependencies();
        AgentRuntimeCorrelationIds correlation = correlation(true);
        AgentRuntimeCorrelationIds foreignCoordinates = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(correlation.runId()),
                null,
                null
        );
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "completed",
                Map.of()
        );

        when(dependencies.repository().completePendingApprovalRun(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.COMPLETED),
                eq("completed"),
                eq(null),
                anyString()
        )).thenReturn(Mono.empty());
        when(dependencies.repository().findRun(correlation.runId())).thenReturn(Mono.just(run(
                foreignCoordinates,
                AgentRuntimeNativeRunStatus.COMPLETED
        )));

        StepVerifier.create(dependencies.service().completeApprovedAction(correlation, execution))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentRuntimeTranscriptException.class)
                        .hasMessageContaining("different outcome or correlation"))
                .verify();

        verify(dependencies.repository(), never()).findToolEvent(
                correlation.runId(),
                correlation.toolCallId(),
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
        );
    }

    private Dependencies dependencies() {
        AgentRuntimeTranscriptRepository repository = mock(AgentRuntimeTranscriptRepository.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setNativeToolTranscriptEnabled(true);
        return new Dependencies(
                repository,
                new AgentRuntimeTranscriptService(
                    repository,
                    new AgentRuntimeTranscriptCodec(new ObjectMapper()),
                    properties,
                    Instant::now,
                    mock(AgentContextPacketService.class)
                )
        );
    }

    private AgentRuntimeCorrelationIds correlation(boolean withToolCall) {
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        return withToolCall ? correlation.withNewToolCallId() : correlation;
    }

    private AgentRuntimeNativeRunRecord run(
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeNativeRunStatus status
    ) {
        Instant now = Instant.now();
        return new AgentRuntimeNativeRunRecord(
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                status,
                "AGENT",
                "a".repeat(64),
                "{}",
                "b".repeat(64),
                3,
                1,
                1,
                "completed",
                null,
                null,
                null,
                null,
                now.minusSeconds(1),
                now,
                now,
                2
        );
    }

    private AgentRuntimeNativeEventRecord event(
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeNativeEventType type,
            String outcome
    ) {
        return new AgentRuntimeNativeEventRecord(
                UUID.randomUUID(),
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                2,
                type,
                correlation.toolCallId(),
                null,
                type == AgentRuntimeNativeEventType.RUN_TERMINAL
                        ? AgentRuntimeActionSafety.TERMINAL
                        : AgentRuntimeActionSafety.SIDE_EFFECT,
                null,
                outcome,
                null,
                "{}",
                "hash",
                "{}",
                List.of(),
                Instant.now()
        );
    }

    private record Dependencies(
            AgentRuntimeTranscriptRepository repository,
            AgentRuntimeTranscriptService service
    ) {
    }
}
