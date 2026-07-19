package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskClaim;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskDispatcher;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskLease;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.CaptureStatus;
import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.StartCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.StartResult;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkspaceChangeSetCaptureServiceTest {

    private static final UUID CAPTURE_ID = UUID.fromString("10000000-0000-4000-8000-000000000387");
    private static final UUID RUN_ID = UUID.fromString("20000000-0000-4000-8000-000000000387");
    private static final UUID STEP_ID = UUID.fromString("30000000-0000-4000-8000-000000000387");
    private static final UUID TASK_ID = UUID.fromString("40000000-0000-4000-8000-000000000387");
    private static final UUID OTHER_TASK_ID = UUID.fromString("50000000-0000-4000-8000-000000000387");
    private static final AssistantScope SCOPE = new AssistantScope(
            "tenant-a",
            UUID.fromString("60000000-0000-4000-8000-000000000387"),
            UUID.fromString("70000000-0000-4000-8000-000000000387"),
            UUID.fromString("80000000-0000-4000-8000-000000000387"));

    @Mock private WorkspaceChangeSetCaptureRepository repository;
    @Mock private SecurityContextAccessor securityContextAccessor;
    @Mock private OrchestrationIdSource idSource;
    @Mock private AgentTaskBoardService taskBoardService;
    @Mock private AgentTaskDispatcher taskDispatcher;

    @Test
    void createPersistsThenClaimsAndRunsOnlyTheExactReturnedTaskBeforeReread() {
        StartResult started = new StartResult(CAPTURE_ID, RUN_ID, STEP_ID, TASK_ID, true);
        CaptureView view = queuedView();
        AgentTask queued = task(TASK_ID, AgentTaskStatus.QUEUED);
        AgentTask completed = task(TASK_ID, AgentTaskStatus.SUCCEEDED);
        AgentTaskClaim claim = new AgentTaskClaim(queued, lease(TASK_ID));
        trustedActor();
        ids();
        when(repository.start(any(StartCommand.class))).thenReturn(Mono.just(started));
        when(taskBoardService.getTask(TASK_ID)).thenReturn(Mono.just(queued));
        when(taskBoardService.claimTask(eq(queued), anyString(),
                eq(WorkspaceChangeSetCaptureService.LEASE_TTL))).thenReturn(Mono.just(claim));
        when(taskDispatcher.runClaim(claim, WorkspaceChangeSetCaptureService.LEASE_TTL))
                .thenReturn(Mono.just(completed));
        when(repository.find(SCOPE, CAPTURE_ID)).thenReturn(Mono.just(view));

        StepVerifier.create(service().create(SCOPE, " main ", " HEAD ", "capture-exact"))
                .expectNext(view)
                .verifyComplete();

        ArgumentCaptor<StartCommand> command = ArgumentCaptor.forClass(StartCommand.class);
        InOrder exactOrder = inOrder(repository, taskBoardService, taskDispatcher);
        exactOrder.verify(repository).start(command.capture());
        exactOrder.verify(taskBoardService).getTask(TASK_ID);
        exactOrder.verify(taskBoardService).claimTask(eq(queued), anyString(),
                eq(WorkspaceChangeSetCaptureService.LEASE_TTL));
        exactOrder.verify(taskDispatcher).runClaim(claim, WorkspaceChangeSetCaptureService.LEASE_TTL);
        exactOrder.verify(repository).find(SCOPE, CAPTURE_ID);
        assertThat(command.getValue().captureId()).isEqualTo(CAPTURE_ID);
        assertThat(command.getValue().taskId()).isEqualTo(TASK_ID);
        assertThat(command.getValue().baseRef()).isEqualTo("main");
        assertThat(command.getValue().headRef()).isEqualTo("HEAD");
        assertThat(command.getValue().requestedBy()).isEqualTo("qa-user-id");
    }

    @Test
    void idempotentReplayRereadsTerminalTaskWithoutClaimingOrExecutingItAgain() {
        StartResult replay = new StartResult(CAPTURE_ID, RUN_ID, STEP_ID, TASK_ID, false);
        CaptureView view = queuedView();
        AgentTask terminal = task(TASK_ID, AgentTaskStatus.SUCCEEDED);
        trustedActor();
        ids();
        when(repository.start(any(StartCommand.class))).thenReturn(Mono.just(replay));
        when(taskBoardService.getTask(TASK_ID)).thenReturn(Mono.just(terminal));
        when(repository.find(SCOPE, CAPTURE_ID)).thenReturn(Mono.just(view));

        StepVerifier.create(service().create(SCOPE, "main", "HEAD", "capture-replay"))
                .expectNext(view)
                .verifyComplete();

        verify(taskBoardService, never()).claimTask(any(), anyString(), any());
        verifyNoInteractions(taskDispatcher);
        verify(repository).find(SCOPE, CAPTURE_ID);
    }

    @Test
    void recoveryDispatchesOnlyQueuedTaskIdsReturnedByTheCaptureLedger() {
        AgentTask first = task(TASK_ID, AgentTaskStatus.QUEUED);
        AgentTask second = task(OTHER_TASK_ID, AgentTaskStatus.QUEUED);
        AgentTaskClaim firstClaim = new AgentTaskClaim(first, lease(TASK_ID));
        AgentTaskClaim secondClaim = new AgentTaskClaim(second, lease(OTHER_TASK_ID));
        when(repository.recoverStaleTaskIds(WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE))
                .thenReturn(Flux.just(TASK_ID));
        when(repository.findQueuedTaskIds(WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE))
                .thenReturn(Flux.just(TASK_ID, OTHER_TASK_ID));
        when(taskBoardService.getTask(TASK_ID)).thenReturn(Mono.just(first));
        when(taskBoardService.getTask(OTHER_TASK_ID)).thenReturn(Mono.just(second));
        when(taskBoardService.claimTask(eq(first), anyString(),
                eq(WorkspaceChangeSetCaptureService.LEASE_TTL))).thenReturn(Mono.just(firstClaim));
        when(taskBoardService.claimTask(eq(second), anyString(),
                eq(WorkspaceChangeSetCaptureService.LEASE_TTL))).thenReturn(Mono.just(secondClaim));
        when(taskDispatcher.runClaim(firstClaim, WorkspaceChangeSetCaptureService.LEASE_TTL))
                .thenReturn(Mono.just(task(TASK_ID, AgentTaskStatus.SUCCEEDED)));
        when(taskDispatcher.runClaim(secondClaim, WorkspaceChangeSetCaptureService.LEASE_TTL))
                .thenReturn(Mono.just(task(OTHER_TASK_ID, AgentTaskStatus.SUCCEEDED)));

        StepVerifier.create(service().recoverQueued()).verifyComplete();

        InOrder exactOrder = inOrder(repository, taskBoardService, taskDispatcher);
        exactOrder.verify(repository).recoverStaleTaskIds(
                WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE);
        exactOrder.verify(repository).findQueuedTaskIds(
                WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE);
        exactOrder.verify(taskBoardService).getTask(TASK_ID);
        exactOrder.verify(taskDispatcher).runClaim(firstClaim, WorkspaceChangeSetCaptureService.LEASE_TTL);
        exactOrder.verify(taskBoardService).getTask(OTHER_TASK_ID);
        exactOrder.verify(taskDispatcher).runClaim(secondClaim, WorkspaceChangeSetCaptureService.LEASE_TTL);
    }

    @Test
    void createRejectsMissingTrustedActorBeforeWritingAnything() {
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.empty());

        StepVerifier.create(service().create(SCOPE, "main", "HEAD", "capture-no-actor"))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("TRUSTED_CONTEXT_CAPTURE_ACTOR_REQUIRED"))
                .verify();

        verifyNoInteractions(repository, taskBoardService, taskDispatcher);
    }

    private WorkspaceChangeSetCaptureService service() {
        return new WorkspaceChangeSetCaptureService(
                repository, securityContextAccessor, idSource, taskBoardService, taskDispatcher);
    }

    private void trustedActor() {
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "qa-user", "qa-user-id", List.of("QA_LEAD"), List.of(),
                        List.of(SCOPE.projectId().toString()), List.of(SCOPE.tenantId()))));
    }

    private void ids() {
        when(idSource.next(anyString())).thenReturn(CAPTURE_ID, RUN_ID, STEP_ID, TASK_ID);
    }

    private CaptureView queuedView() {
        return new CaptureView(
                CAPTURE_ID, SCOPE.workspaceId(), CaptureStatus.QUEUED,
                "local:" + "a".repeat(64), "main", "HEAD", "qa-user-id",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Instant.parse("2026-07-13T08:00:00Z"),
                Optional.empty());
    }

    private AgentTask task(UUID taskId, AgentTaskStatus status) {
        AgentTask task = new AgentTask();
        task.setId(taskId);
        task.setStatus(status);
        return task;
    }

    private AgentTaskLease lease(UUID taskId) {
        AgentTaskLease lease = new AgentTaskLease();
        lease.setTaskId(taskId);
        lease.setWorkerId("capture-worker");
        lease.setFencingToken(1L);
        return lease;
    }
}
