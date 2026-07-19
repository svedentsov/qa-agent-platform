package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptServiceDeadlineTest {

    @Test
    void timeoutClosesPendingIdempotentReadInsteadOfRecoveringWithFreshBudget() {
        AgentRuntimeTranscriptRepository repository = mock(AgentRuntimeTranscriptRepository.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setNativeToolTranscriptEnabled(true);
        AgentRuntimeTranscriptService service = new AgentRuntimeTranscriptService(
                repository,
                new AgentRuntimeTranscriptCodec(new ObjectMapper()),
                properties,
                Instant::now,
                mock(AgentContextPacketService.class)
        );
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID toolCallId = UUID.randomUUID();
        AgentRuntimeNativeEventRecord pending = event(
                correlation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                toolCallId,
                AgentRuntimeActionSafety.PURE_READ
        );
        AgentRuntimeNativeEventRecord terminal = event(
                correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                null,
                AgentRuntimeActionSafety.TERMINAL
        );
        AgentRuntimeResult timeout = new AgentRuntimeResult(
                "deadline exceeded",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.TIMEOUT,
                java.util.List.of()
        );

        when(repository.findEvents(correlation.runId())).thenReturn(Flux.just(pending));
        when(repository.completeRunFenced(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.TIMEOUT),
                eq("deadline exceeded"),
                eq(AgentRuntimeStatus.TIMEOUT.name()),
                any(String.class),
                isNull()
        )).thenReturn(Mono.just(terminal));

        StepVerifier.create(service.complete(correlation, timeout))
                .assertNext(result -> assertThat(result).isSameAs(timeout))
                .verifyComplete();

        verify(repository).completeRunFenced(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.TIMEOUT),
                eq("deadline exceeded"),
                eq(AgentRuntimeStatus.TIMEOUT.name()),
                any(String.class),
                isNull()
        );
    }

    @Test
    void failedTerminalResultAppendsOneRunTerminalAfterEveryDecisionWasObserved() {
        AgentRuntimeTranscriptRepository repository = mock(AgentRuntimeTranscriptRepository.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setNativeToolTranscriptEnabled(true);
        AgentRuntimeTranscriptService service = new AgentRuntimeTranscriptService(
                repository,
                new AgentRuntimeTranscriptCodec(new ObjectMapper()),
                properties,
                Instant::now,
                mock(AgentContextPacketService.class)
        );
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID toolCallId = UUID.randomUUID();
        AgentRuntimeNativeEventRecord decision = event(
                correlation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                toolCallId,
                AgentRuntimeActionSafety.SIDE_EFFECT
        );
        AgentRuntimeNativeEventRecord observation = event(
                correlation,
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                toolCallId,
                AgentRuntimeActionSafety.SIDE_EFFECT
        );
        AgentRuntimeNativeEventRecord terminal = event(
                correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                null,
                AgentRuntimeActionSafety.TERMINAL
        );
        AgentRuntimeResult failed = new AgentRuntimeResult(
                "Missing required fields: tableSchema, goal.",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.FAILED,
                java.util.List.of()
        );

        when(repository.findEvents(correlation.runId())).thenReturn(Flux.just(decision, observation));
        when(repository.completeRunFenced(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.FAILED),
                eq(failed.finalAnswer()),
                eq(AgentRuntimeStatus.FAILED.name()),
                any(String.class),
                isNull()
        )).thenReturn(Mono.just(terminal));

        StepVerifier.create(service.complete(correlation, failed))
                .assertNext(result -> assertThat(result).isSameAs(failed))
                .verifyComplete();

        verify(repository, times(1)).completeRunFenced(
                eq(correlation),
                eq(AgentRuntimeNativeRunStatus.FAILED),
                eq(failed.finalAnswer()),
                eq(AgentRuntimeStatus.FAILED.name()),
                any(String.class),
                isNull()
        );
    }

    private static AgentRuntimeNativeEventRecord event(
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeNativeEventType type,
            UUID toolCallId,
            AgentRuntimeActionSafety safety
    ) {
        return new AgentRuntimeNativeEventRecord(
                UUID.randomUUID(),
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                1L,
                type,
                toolCallId,
                type == AgentRuntimeNativeEventType.DECISION_PENDING ? "SOURCE_SEARCH" : null,
                safety,
                type == AgentRuntimeNativeEventType.DECISION_PENDING ? "idempotency" : null,
                type == AgentRuntimeNativeEventType.RUN_TERMINAL ? AgentRuntimeStatus.TIMEOUT.name() : null,
                type == AgentRuntimeNativeEventType.RUN_TERMINAL ? AgentRuntimeStatus.TIMEOUT.name() : null,
                "{}",
                "hash",
                "{}",
                List.of(),
                Instant.now()
        );
    }

    private static AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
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
    }
}
