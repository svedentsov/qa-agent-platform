package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskResultPersistenceException;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.CompleteWorkspaceStepUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkspaceTaskExecutionResultHandlerTest {

    @Mock AgentTaskBoardRepository boardRepository;
    @Mock AgentTaskBoardService boardService;
    @Mock WorkspaceExecutionArtifactStore artifactStore;
    @Mock CompleteWorkspaceStepUseCase completeStep;
    @Mock OrchestrationTimeSource timeSource;
    @Mock OrchestrationIdSource idSource;
    @Mock RequirementPublishPauseCoordinator pauseCoordinator;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void storesOutputAndCompletesOnlyThroughVerifiedReceipt() {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID typedArtifactId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        AgentTask task = task(taskId, boardId, workspaceId, runId, stepId, true);
        AgentTaskBoard board = board(boardId, workspaceId, projectId, sessionId);
        AgentTask saved = task(taskId, boardId, workspaceId, runId, stepId, true);
        saved.setStatus(AgentTaskStatus.SUCCEEDED);
        AgentRuntimeResult result = new AgentRuntimeResult("""
                {"summary":"Verified result","artifacts":{"j1.requirement-model":{"requirements":1}},
                 "checks":{"schema":"PASSED"}}
                """, false, List.of(), List.of(Map.of("event", "done")),
                null,
                java.util.List.of());

        when(boardRepository.findById(boardId)).thenReturn(Mono.just(board));
        when(timeSource.now()).thenReturn(now);
        when(idSource.next("workspace-step-result-artifact")).thenReturn(artifactId, typedArtifactId);
        when(idSource.next("workspace-step-receipt")).thenReturn(receiptId);
        when(artifactStore.store(any())).thenAnswer(invocation -> {
            WorkspaceExecutionArtifactStore.StoreCommand command = invocation.getArgument(0);
            return Mono.just(new WorkspaceExecutionArtifactStore.StoredArtifact(
                    command.artifactId(), command.workspaceId(), command.boardId(), command.runId(),
                    command.stepId(), command.taskId(), command.scope().tenantId(),
                    command.scope().projectId(), command.scope().sessionId(), command.artifactType(),
                    "b".repeat(64), command.payloadJson().getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                    command.payloadJson(), command.createdAt()));
        });
        when(completeStep.complete(any(), any())).thenAnswer(invocation -> {
            WorkspaceExecutionContracts.WorkerReceipt receipt = invocation.getArgument(0);
            return Mono.just(new WorkspaceExecutionContracts.CompletionResult(
                    receipt.receiptId(), true, receipt.outcome(), List.of(), receipt.outcome(), UUID.randomUUID()));
        });
        when(boardService.getTask(taskId)).thenReturn(Mono.just(saved));

        WorkspaceTaskExecutionResultHandler handler = handler();
        StepVerifier.create(handler.persistResult(
                        task, "worker-1", 7L, result,
                        Map.of("immutable", true, "status", "SUCCEEDED", "finalAnswer", "Verified result")))
                .expectNext(saved)
                .verifyComplete();

        ArgumentCaptor<WorkspaceExecutionArtifactStore.StoreCommand> artifact =
                ArgumentCaptor.forClass(WorkspaceExecutionArtifactStore.StoreCommand.class);
        verify(artifactStore, times(2)).store(artifact.capture());
        assertThat(artifact.getAllValues()).allSatisfy(value -> {
            assertThat(value.workspaceId()).isEqualTo(workspaceId);
            assertThat(value.scope().sessionId()).isEqualTo(sessionId);
        });
        assertThat(artifact.getAllValues()).extracting(WorkspaceExecutionArtifactStore.StoreCommand::artifactType)
                .containsExactly("WORKSPACE_STEP_RESULT", "j1.requirement-model");
        assertThat(artifact.getAllValues().get(1).payloadJson()).contains("Verified result", "requirements");

        ArgumentCaptor<WorkspaceExecutionContracts.WorkerReceipt> receipt =
                ArgumentCaptor.forClass(WorkspaceExecutionContracts.WorkerReceipt.class);
        verify(completeStep).complete(receipt.capture(), any());
        assertThat(receipt.getValue().receiptId()).isEqualTo(receiptId);
        assertThat(receipt.getValue().fencingToken()).isEqualTo(7);
        assertThat(receipt.getValue().capabilityId()).isEqualTo("qa.requirements.analyze");
        assertThat(receipt.getValue().outcome()).isEqualTo(WorkspaceExecutionContracts.StepOutcome.SUCCEEDED);
        assertThat(receipt.getValue().artifacts()).hasSize(2);
        assertThat(receipt.getValue().artifacts()).extracting(
                WorkspaceExecutionContracts.ArtifactClaim::artifactType)
                .containsExactly("WORKSPACE_STEP_RESULT", "j1.requirement-model");
    }

    @Test
    void malformedWorkspaceEnvelopeCannotFallBackToGenericSuccess() {
        UUID workspaceId = UUID.randomUUID();
        AgentTask task = task(
                UUID.randomUUID(), UUID.randomUUID(), workspaceId,
                UUID.randomUUID(), UUID.randomUUID(), false);
        WorkspaceTaskExecutionResultHandler handler = handler();

        assertThat(handler.supports(task)).isTrue();
        StepVerifier.create(handler.persistResult(
                        task, "worker", 1L,
                        new AgentRuntimeResult("answer", false, List.of(), List.of(),
                        null,
                        java.util.List.of()),
                        Map.of("status", "SUCCEEDED")))
                .expectError(AgentTaskResultPersistenceException.class)
                .verify();

        verify(artifactStore, never()).store(any());
        verify(completeStep, never()).complete(any(), any());
    }

    @Test
    void missingTypedDependencyIsPersistedAsSkippedNotSyntheticFailureOrSuccess() {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-12T12:00:00Z");
        AgentTask task = task(taskId, boardId, workspaceId, runId, stepId, true);
        AgentTaskBoard board = board(boardId, workspaceId, projectId, sessionId);
        AgentTask saved = task(taskId, boardId, workspaceId, runId, stepId, true);

        when(boardRepository.findById(boardId)).thenReturn(Mono.just(board));
        when(timeSource.now()).thenReturn(now);
        when(idSource.next("workspace-step-result-artifact")).thenReturn(artifactId);
        when(idSource.next("workspace-step-receipt")).thenReturn(receiptId);
        when(artifactStore.store(any())).thenAnswer(invocation -> {
            WorkspaceExecutionArtifactStore.StoreCommand command = invocation.getArgument(0);
            return Mono.just(new WorkspaceExecutionArtifactStore.StoredArtifact(
                    command.artifactId(), command.workspaceId(), command.boardId(), command.runId(),
                    command.stepId(), command.taskId(), command.scope().tenantId(),
                    command.scope().projectId(), command.scope().sessionId(), command.artifactType(),
                    "b".repeat(64), command.payloadJson().length(), command.payloadJson(), command.createdAt()));
        });
        when(completeStep.complete(any(), any())).thenAnswer(invocation -> {
            WorkspaceExecutionContracts.WorkerReceipt receipt = invocation.getArgument(0);
            return Mono.just(new WorkspaceExecutionContracts.CompletionResult(
                    receipt.receiptId(), true, receipt.outcome(), List.of(), receipt.outcome(), UUID.randomUUID()));
        });
        when(boardService.getTask(taskId)).thenReturn(Mono.just(saved));

        WorkspaceJourneyCapabilityUnavailableException missing =
                new WorkspaceJourneyCapabilityUnavailableException(
                        "qa.requirements.analyze",
                        "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING",
                        com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
        StepVerifier.create(handler().persistFailure(
                        task, "worker-1", 7L, missing,
                        Map.of(
                                "failureCode", missing.failureCode(),
                                "evaluationDisposition", missing.disposition().name())))
                .expectNext(saved)
                .verifyComplete();

        ArgumentCaptor<WorkspaceExecutionContracts.WorkerReceipt> receipt =
                ArgumentCaptor.forClass(WorkspaceExecutionContracts.WorkerReceipt.class);
        verify(completeStep).complete(receipt.capture(), any());
        assertThat(receipt.getValue().outcome())
                .isEqualTo(WorkspaceExecutionContracts.StepOutcome.SKIPPED);
        assertThat(receipt.getValue().exitCode()).isEqualTo(3);

        ArgumentCaptor<WorkspaceExecutionArtifactStore.StoreCommand> artifact =
                ArgumentCaptor.forClass(WorkspaceExecutionArtifactStore.StoreCommand.class);
        verify(artifactStore).store(artifact.capture());
        assertThat(artifact.getValue().payloadJson())
                .contains("J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING", "NOT_EVALUATED", "SKIPPED")
                .doesNotContain("SUCCEEDED");
    }

    @Test
    void approvalPauseUsesNonTerminalWaitingTransitionWithoutArtifactOrStepReceipt() {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pauseId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        AgentTask task = task(taskId, boardId, workspaceId, runId, stepId, true);
        AgentTask waiting = task(taskId, boardId, workspaceId, runId, stepId, true);
        waiting.setStatus(AgentTaskStatus.WAITING_APPROVAL);
        WorkspaceJourneyApprovalPauseException signal =
                new WorkspaceJourneyApprovalPauseException(
                        RequirementPublishPauseCoordinator.FLOW_ID,
                        pauseId,
                        "J1_PUBLISH_APPROVAL_PENDING",
                        com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);

        when(pauseCoordinator.waitForApproval(
                any(RequirementPublishPauseCoordinator.WaitCommand.class))).thenReturn(Mono.just(
                new RequirementPublishPauseCoordinator.WaitResult(
                        "WAITING_APPROVAL", Optional.of(approvalId), "PENDING")));
        when(boardService.getTask(taskId)).thenReturn(Mono.just(waiting));

        WorkspaceTaskExecutionResultHandler handler = new WorkspaceTaskExecutionResultHandler(
                boardRepository, boardService, artifactStore, completeStep,
                mapper, timeSource, idSource,
                List.of(new RequirementPublishPauseCoordinatorAdapter(pauseCoordinator)));
        StepVerifier.create(handler.persistFailure(
                        task, "worker-1", 7L, new RuntimeException("wrapped", signal),
                        Map.of("failureCode", signal.failureCode())))
                .expectNext(waiting)
                .verifyComplete();

        ArgumentCaptor<RequirementPublishPauseCoordinator.WaitCommand> command =
                ArgumentCaptor.forClass(RequirementPublishPauseCoordinator.WaitCommand.class);
        verify(pauseCoordinator).waitForApproval(command.capture());
        assertThat(command.getValue().pauseId()).isEqualTo(pauseId);
        assertThat(command.getValue().taskId()).isEqualTo(taskId);
        assertThat(command.getValue().workerId()).isEqualTo("worker-1");
        assertThat(command.getValue().fencingToken()).isEqualTo(7);
        assertThat(command.getValue().disposition()).isEqualTo("NOT_EVALUATED");
        assertThat(signal.flowId()).isEqualTo(RequirementPublishPauseCoordinator.FLOW_ID);
        verify(artifactStore, never()).store(any());
        verify(completeStep, never()).complete(any(), any());
    }

    @Test
    void approvalPauseFailsClosedWhenItsFlowHasNoCoordinator() {
        AgentTask task = task(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), true);
        WorkspaceJourneyApprovalPauseException signal =
                new WorkspaceJourneyApprovalPauseException(
                        "j2.regression-ci", UUID.randomUUID(),
                        "J2_CI_APPROVAL_PENDING",
                        com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);

        StepVerifier.create(handler().persistFailure(
                        task, "worker-1", 9L, signal, Map.of()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentTaskResultPersistenceException.class)
                        .hasMessageContaining("j2.regression-ci")
                        .hasMessageContaining("found 0"))
                .verify();

        verify(artifactStore, never()).store(any());
        verify(completeStep, never()).complete(any(), any());
    }

    @Test
    void approvalPauseFailsClosedWhenItsFlowHasDuplicateCoordinators() {
        WorkspaceJourneyApprovalPauseCoordinator first =
                org.mockito.Mockito.mock(WorkspaceJourneyApprovalPauseCoordinator.class);
        WorkspaceJourneyApprovalPauseCoordinator second =
                org.mockito.Mockito.mock(WorkspaceJourneyApprovalPauseCoordinator.class);
        when(first.flowId()).thenReturn(RequirementPublishPauseCoordinator.FLOW_ID);
        when(second.flowId()).thenReturn(RequirementPublishPauseCoordinator.FLOW_ID);
        AgentTask task = task(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), true);
        WorkspaceJourneyApprovalPauseException signal =
                new WorkspaceJourneyApprovalPauseException(
                        RequirementPublishPauseCoordinator.FLOW_ID, UUID.randomUUID(),
                        "J1_PUBLISH_APPROVAL_PENDING",
                        com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler.Disposition.BLOCKED);
        WorkspaceTaskExecutionResultHandler handler = new WorkspaceTaskExecutionResultHandler(
                boardRepository, boardService, artifactStore, completeStep,
                mapper, timeSource, idSource, List.of(first, second));

        StepVerifier.create(handler.persistFailure(
                        task, "worker-1", 9L, signal, Map.of()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentTaskResultPersistenceException.class)
                        .hasMessageContaining("found 2"))
                .verify();

        verify(first, never()).waitForApproval(any());
        verify(second, never()).waitForApproval(any());
        verify(artifactStore, never()).store(any());
        verify(completeStep, never()).complete(any(), any());
    }

    private WorkspaceTaskExecutionResultHandler handler() {
        return new WorkspaceTaskExecutionResultHandler(
                boardRepository, boardService, artifactStore, completeStep,
                mapper, timeSource, idSource);
    }

    private AgentTask task(
            UUID taskId,
            UUID boardId,
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            boolean completeShape
    ) {
        AgentTask task = new AgentTask();
        task.setId(taskId);
        task.setBoardId(boardId);
        task.setStatus(AgentTaskStatus.RUNNING);
        task.setCapabilityProfile("TASK_WORKER");
        task.setInputPayload("""
                {
                  "schemaVersion":"workspace-step-task-v1",
                  "workspaceId":"%s",
                  "runId":"%s",
                  "stepId":"%s",
                  "stepKey":"requirements",
                  "capabilityId":"qa.requirements.analyze",
                  "capabilityVersion":"1",
                  %s
                  "inputHash":"%s",
                  "input":{"query":"Analyze requirements","expectedArtifacts":["j1.requirement-model"],
                           "requiredChecks":["schema"]}
                }
                """.formatted(
                workspaceId, runId, stepId,
                completeShape ? "\"capabilityType\":\"SYSTEM_AGENT\"," : "",
                "a".repeat(64)));
        return task;
    }

    private AgentTaskBoard board(
            UUID boardId,
            UUID workspaceId,
            UUID projectId,
            UUID sessionId
    ) {
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(boardId);
        board.setWorkspaceId(workspaceId.toString());
        board.setTenantId("tenant-a");
        board.setProjectId(projectId);
        board.setSessionId(sessionId);
        return board;
    }
}
