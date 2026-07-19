package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalTerminalizationServiceTest {

    @Test
    void rejectionClosesExactNativeCheckpointThenControlledStopsCorrelatedTask() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        PendingApproval approval = approval(coordinates);
        AgentRuntimeCorrelationIds expected = coordinates.correlation();

        when(dependencies.transcript().enabled()).thenReturn(true);
        when(dependencies.transcript().completeRejectedAction(any(), any()))
                .thenReturn(Mono.empty());
        stubTerminalization(dependencies.tasks(), expected, TaskStatus.CONTROLLED_STOP);

        StepVerifier.create(dependencies.service().terminalizeRejected(approval))
                .verifyComplete();

        InOrder ordered = inOrder(dependencies.transcript(), dependencies.tasks());
        ordered.verify(dependencies.transcript()).completeRejectedAction(any(), any());
        ordered.verify(dependencies.tasks()).terminalizeApprovalTask(
                eq(expected),
                eq(TaskStatus.CONTROLLED_STOP),
                any()
        );
    }

    @Test
    void approvedSuccessCompletesTheSameRunAndTask() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        PendingApproval approval = approval(coordinates);
        AgentRuntimeCorrelationIds expected = coordinates.correlation();
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "approved execution completed",
                Map.of()
        );

        when(dependencies.transcript().enabled()).thenReturn(true);
        when(dependencies.transcript().completeApprovedAction(expected, execution))
                .thenReturn(Mono.just(execution));
        stubTerminalization(dependencies.tasks(), expected, TaskStatus.COMPLETED);

        StepVerifier.create(dependencies.service().terminalizeApproved(approval, execution))
                .verifyComplete();

        InOrder ordered = inOrder(dependencies.transcript(), dependencies.tasks());
        ordered.verify(dependencies.transcript()).completeApprovedAction(expected, execution);
        ordered.verify(dependencies.tasks()).terminalizeApprovalTask(
                eq(expected), eq(TaskStatus.COMPLETED), any());
    }

    @Test
    void approvedExecutionFailureFailsTheSameRunAndTask() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        PendingApproval approval = approval(coordinates);
        AgentRuntimeCorrelationIds expected = coordinates.correlation();
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.FAILURE,
                "approved execution failed",
                Map.of("failureCode", "CAPABILITY_FAILURE")
        );

        when(dependencies.transcript().enabled()).thenReturn(true);
        when(dependencies.transcript().completeApprovedAction(expected, execution))
                .thenReturn(Mono.just(execution));
        stubTerminalization(dependencies.tasks(), expected, TaskStatus.FAILED);

        StepVerifier.create(dependencies.service().terminalizeApproved(approval, execution))
                .verifyComplete();

        verify(dependencies.tasks()).terminalizeApprovalTask(
                eq(expected), eq(TaskStatus.FAILED), any());
    }

    @Test
    void transcriptConflictFailsClosedWithoutTerminalizingTaskProjection() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        PendingApproval approval = approval(coordinates);
        AgentRuntimeCorrelationIds expected = coordinates.correlation();
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "approved execution completed",
                Map.of()
        );

        when(dependencies.transcript().enabled()).thenReturn(true);
        when(dependencies.transcript().completeApprovedAction(any(), any()))
                .thenReturn(Mono.error(new IllegalStateException("correlation conflict")));
        stubTerminalization(dependencies.tasks(), expected, TaskStatus.COMPLETED);

        StepVerifier.create(dependencies.service().terminalizeApproved(approval, execution))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("correlation conflict"))
                .verify();

        verify(dependencies.tasks()).terminalizeApprovalTask(
                eq(expected), eq(TaskStatus.COMPLETED), any());
    }

    @Test
    void missingToolCallCorrelationFailsBeforeAnyDurableMutation() {
        Dependencies dependencies = dependencies();
        Coordinates coordinates = coordinates();
        PendingApproval malformed = approval(coordinates);
        malformed.setContext(malformed.getContext().replace(
                "\"toolCallId\": \"" + coordinates.toolCallId() + "\"",
                "\"workspaceId\": \"" + UUID.randomUUID() + "\""
        ));

        StepVerifier.create(dependencies.service().terminalizeRejected(malformed))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("toolCallId"))
                .verify();

        verify(dependencies.transcript(), never()).completeRejectedAction(any(), any());
        verify(dependencies.tasks(), never()).terminalizeApprovalTask(any(), any(), any());
    }

    private void stubTerminalization(
            TaskLifecycleService tasks,
            AgentRuntimeCorrelationIds correlation,
            TaskStatus status
    ) {
        when(tasks.terminalizeApprovalTask(
                org.mockito.ArgumentMatchers.eq(correlation),
                org.mockito.ArgumentMatchers.eq(status),
                any())).thenAnswer(invocation -> {
            Supplier<Mono<Void>> companion = invocation.getArgument(2);
            return companion.get();
        });
    }

    private Dependencies dependencies() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        TaskLifecycleService tasks = mock(TaskLifecycleService.class);
        return new Dependencies(
                transcript,
                tasks,
                new AgentRuntimeApprovalTerminalizationService(
                        transcript,
                        tasks,
                        new ObjectMapper()
                )
        );
    }

    private PendingApproval approval(Coordinates coordinates) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(UUID.randomUUID().toString())
                .actionToApprove("CALL_AGENT gated-agent")
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .context("""
                        {
                          "source": "agent-runtime",
                          "resume": {
                            "taskId": "%s",
                            "sessionId": "%s",
                            "runtimeCorrelation": {
                              "sessionId": "%s",
                              "branchId": "%s",
                              "turnId": "%s",
                              "taskId": "%s",
                              "runId": "%s",
                              "executionId": "%s",
                              "toolCallId": "%s"
                            }
                          }
                        }
                        """.formatted(
                        coordinates.taskId(),
                        coordinates.sessionId(),
                        coordinates.sessionId(),
                        coordinates.branchId(),
                        coordinates.turnId(),
                        coordinates.taskId(),
                        coordinates.runId(),
                        coordinates.executionId(),
                        coordinates.toolCallId()
                ))
                .build();
    }

    private Coordinates coordinates() {
        return new Coordinates(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
        );
    }

    private record Dependencies(
            AgentRuntimeTranscriptService transcript,
            TaskLifecycleService tasks,
            AgentRuntimeApprovalTerminalizationService service
    ) {
    }

    private record Coordinates(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID runId,
            UUID executionId,
            UUID toolCallId
    ) {
        AgentRuntimeCorrelationIds correlation() {
            return AgentRuntimeCorrelationIds.forAcceptedTurn(
                    new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                            new AgentRuntimeCorrelationIds.SessionId(sessionId),
                            new AgentRuntimeCorrelationIds.BranchId(branchId),
                            new AgentRuntimeCorrelationIds.TurnId(turnId)
                    ),
                    new AgentRuntimeCorrelationIds.TaskId(taskId),
                    new AgentRuntimeCorrelationIds.RunId(runId),
                    new AgentRuntimeCorrelationIds.ExecutionId(executionId),
                    null
            ).withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(toolCallId));
        }
    }
}
