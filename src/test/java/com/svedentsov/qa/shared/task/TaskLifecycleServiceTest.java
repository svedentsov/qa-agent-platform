package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.orchestration.runtime.AgentSessionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskLifecycleServiceTest {

    private final AsyncTaskRepository repository = mock(AsyncTaskRepository.class);
    private final AgentSessionLifecycleService lifecycleService = new AgentSessionLifecycleService(
            null,
            new OrchestrationBackgroundProcessSupervisor()
    );
    private final TaskLifecycleService service = new TaskLifecycleService(
            repository,
            lifecycleService,
            new OrchestrationBackgroundProcessSupervisor()
    );

    @Test
    void registerStreamTaskMarksSessionLifecycleRunning() {
        UUID sessionId = UUID.randomUUID();
        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.empty());
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            task.setId(UUID.randomUUID());
            return Mono.just(task);
        });

        StepVerifier.create(service.registerStreamTask(sessionId))
                .assertNext(taskId -> {
                    AgentSessionLifecycleService.AgentSessionLifecycleState state = lifecycleService.snapshot(sessionId);
                    assertThat(state.status()).isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
                    assertThat(state.activeTaskId()).isEqualTo(taskId);
                })
                .verifyComplete();
    }

    @Test
    void cancelMarksLifecycleCancelledEvenWithoutLocalRunningRecord() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        lifecycleService.markRunning(sessionId, taskId);
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();

        stubAtomicTransitions(task);

        StepVerifier.create(service.cancel(taskId))
                .verifyComplete();

        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.CANCELLED);
    }

    @Test
    void completedCallbackCannotOverwriteFailedTerminalStatus() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        List<TaskStatus> persistedStatuses = new ArrayList<>();

        stubAtomicTransitions(task, persistedStatuses);

        StepVerifier.create(service.failTask(taskId, new IllegalStateException("runtime timeout")))
                .verifyComplete();
        StepVerifier.create(service.completeTask(taskId))
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.FAILED);
        assertThat(persistedStatuses).containsExactly(TaskStatus.FAILED);
    }

    @Test
    void controlledStopUsesExactTerminalStatusAndCannotBeOverwritten() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        lifecycleService.markRunning(sessionId, taskId);
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        List<TaskStatus> persistedStatuses = new ArrayList<>();

        stubAtomicTransitions(task, persistedStatuses);

        StepVerifier.create(service.markTaskControlledStop(taskId))
                .verifyComplete();
        StepVerifier.create(service.completeTask(taskId))
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.CONTROLLED_STOP);
        assertThat(persistedStatuses).containsExactly(TaskStatus.CONTROLLED_STOP);
        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
        assertThat(lifecycleService.snapshot(sessionId).resumeReason()).isEqualTo("runtime-controlled-stop");
    }

    @Test
    void timeoutUsesExactTerminalStatusAndCannotBeOverwritten() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        lifecycleService.markRunning(sessionId, taskId);
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        List<TaskStatus> persistedStatuses = new ArrayList<>();

        stubAtomicTransitions(task, persistedStatuses);

        StepVerifier.create(service.markTaskTimedOut(taskId))
                .verifyComplete();
        StepVerifier.create(service.completeTask(taskId))
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.TIMEOUT);
        assertThat(task.getErrorMessage()).isEqualTo("Agent runtime finished with status TIMEOUT.");
        assertThat(persistedStatuses).containsExactly(TaskStatus.TIMEOUT);
        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
        assertThat(lifecycleService.snapshot(sessionId).resumeReason()).isEqualTo("runtime-timeout");
    }

    @Test
    void completedCallbackCannotOverwritePendingApprovalStatus() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        List<TaskStatus> persistedStatuses = new ArrayList<>();

        stubAtomicTransitions(task, persistedStatuses);

        StepVerifier.create(service.markTaskPendingApproval(taskId))
                .verifyComplete();
        StepVerifier.create(service.completeTask(taskId))
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.PENDING_APPROVAL);
        assertThat(persistedStatuses).containsExactly(TaskStatus.PENDING_APPROVAL);
        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RESUME_PENDING);
    }

    @Test
    void losingAtomicTransitionDoesNotApplyLifecycleSideEffects() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        lifecycleService.markRunning(sessionId, taskId);
        String[] expectedSources = {TaskStatus.RUNNING.name()};
        when(repository.compareAndSetStatus(
                eq(taskId),
                eq(TaskStatus.COMPLETED),
                aryEq(expectedSources)
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.completeTask(taskId))
                .verifyComplete();

        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
        verify(repository).compareAndSetStatus(
                eq(taskId),
                eq(TaskStatus.COMPLETED),
                aryEq(expectedSources)
        );
        verify(repository, never()).findById(taskId);
        verify(repository, never()).save(any(AsyncTask.class));
    }

    @Test
    void failedTransitionUsesEveryAllowedNonTerminalSourceInOneCas() {
        UUID taskId = UUID.randomUUID();
        String[] expectedSources = {
                TaskStatus.RUNNING.name(),
                TaskStatus.PENDING_APPROVAL.name(),
                TaskStatus.CANCELLATION_REQUESTED.name()
        };
        when(repository.compareAndSetStatusWithError(
                eq(taskId),
                eq(TaskStatus.FAILED),
                eq("provider unavailable"),
                aryEq(expectedSources)
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.failTask(taskId, new IllegalStateException("provider unavailable")))
                .verifyComplete();

        verify(repository).compareAndSetStatusWithError(
                eq(taskId),
                eq(TaskStatus.FAILED),
            eq("provider unavailable"),
            aryEq(expectedSources)
        );
    }

    @Test
    void failTaskAfterTerminalResponseDoesNotPoisonControlledStream() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AtomicReference<AsyncTask> persistedTask = new AtomicReference<>();

        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.empty());
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            task.setId(taskId);
            persistedTask.set(task);
            return Mono.just(task);
        });

        StepVerifier.create(service.registerStreamTask(sessionId))
                .expectNext(taskId)
                .verifyComplete();

        stubAtomicTransitions(persistedTask.get());

        StepVerifier.create(service.getTaskStream(taskId).orElseThrow())
                .then(() -> service.failTaskAfterTerminalResponse(
                        taskId,
                        new IllegalStateException("source no longer exists")
                ).subscribe())
                .verifyComplete();

        assertThat(persistedTask.get().getStatus()).isEqualTo(TaskStatus.FAILED);
        assertThat(persistedTask.get().getErrorMessage()).isEqualTo("source no longer exists");
    }

    @Test
    void cancelledTransitionUsesEveryAllowedNonTerminalSourceInOneCas() {
        UUID taskId = UUID.randomUUID();
        String[] expectedSources = {
                TaskStatus.RUNNING.name(),
                TaskStatus.PENDING_APPROVAL.name(),
                TaskStatus.CANCELLATION_REQUESTED.name()
        };
        when(repository.compareAndSetStatus(
                eq(taskId),
                eq(TaskStatus.CANCELLED),
                aryEq(expectedSources)
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.cancel(taskId))
                .verifyComplete();

        verify(repository).compareAndSetStatus(
                eq(taskId),
                eq(TaskStatus.CANCELLED),
                aryEq(expectedSources)
        );
    }

    @Test
    void approvalReentryTerminalizesOnlyExactPendingTaskAndUpdatesLifecycle() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = approvalCorrelation(sessionId, taskId);
        AsyncTask pending = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.PENDING_APPROVAL)
                .build();
        lifecycleService.markPendingApproval(sessionId, taskId);

        when(repository.compareAndSetApprovalTerminalStatus(
                taskId,
                sessionId,
                TaskStatus.CONTROLLED_STOP
        )).thenAnswer(ignored -> {
            pending.setStatus(TaskStatus.CONTROLLED_STOP);
            return Mono.just(pending);
        });

        StepVerifier.create(service.terminalizeApprovalTask(
                        correlation,
                        TaskStatus.CONTROLLED_STOP
                ))
                .verifyComplete();

        assertThat(pending.getStatus()).isEqualTo(TaskStatus.CONTROLLED_STOP);
        assertThat(lifecycleService.snapshot(sessionId).resumeReason())
                .isEqualTo("runtime-controlled-stop");
        verify(repository).compareAndSetApprovalTerminalStatus(
                taskId,
                sessionId,
                TaskStatus.CONTROLLED_STOP
        );
    }

    @Test
    void repeatedSameApprovalTerminalizationIsIdempotent() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = approvalCorrelation(sessionId, taskId);
        AsyncTask completed = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.COMPLETED)
                .build();

        when(repository.compareAndSetApprovalTerminalStatus(
                taskId,
                sessionId,
                TaskStatus.COMPLETED
        )).thenReturn(Mono.empty());
        when(repository.findById(taskId)).thenReturn(Mono.just(completed));

        StepVerifier.create(service.terminalizeApprovalTask(correlation, TaskStatus.COMPLETED))
                .verifyComplete();

        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.NEW);
        verify(repository).findById(taskId);
    }

    @Test
    void approvalTerminalizationFailsClosedForTaskOwnedByDifferentSession() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = approvalCorrelation(sessionId, taskId);
        AsyncTask foreign = AsyncTask.builder()
                .id(taskId)
                .sessionId(UUID.randomUUID())
                .status(TaskStatus.PENDING_APPROVAL)
                .build();

        when(repository.compareAndSetApprovalTerminalStatus(
                taskId,
                sessionId,
                TaskStatus.COMPLETED
        )).thenReturn(Mono.empty());
        when(repository.findById(taskId)).thenReturn(Mono.just(foreign));

        StepVerifier.create(service.terminalizeApprovalTask(correlation, TaskStatus.COMPLETED))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("correlated session"))
                .verify();
    }

    private void stubAtomicTransitions(AsyncTask task) {
        stubAtomicTransitions(task, new ArrayList<>());
    }

    private void stubAtomicTransitions(AsyncTask task, List<TaskStatus> persistedStatuses) {
        when(repository.compareAndSetStatus(
                eq(task.getId()),
                any(TaskStatus.class),
                any(String[].class)
        ))
                .thenAnswer(invocation -> applyAtomicTransition(
                        task,
                        invocation.getArgument(1),
                        null,
                        invocation.getArgument(2),
                        persistedStatuses
                ));
        when(repository.compareAndSetStatusWithError(
                eq(task.getId()),
                any(TaskStatus.class),
                anyString(),
                any(String[].class)
        )).thenAnswer(invocation -> applyAtomicTransition(
                task,
                invocation.getArgument(1),
                invocation.getArgument(2),
                invocation.getArgument(3),
                persistedStatuses
        ));
    }

    private Mono<AsyncTask> applyAtomicTransition(
            AsyncTask task,
            TaskStatus target,
            String errorMessage,
            String[] allowedSources,
            List<TaskStatus> persistedStatuses
    ) {
        if (!Arrays.asList(allowedSources).contains(task.getStatus().name())) {
            return Mono.empty();
        }
        task.setStatus(target);
        if (errorMessage != null) {
            task.setErrorMessage(errorMessage);
        }
        persistedStatuses.add(target);
        return Mono.just(task);
    }

    private AgentRuntimeCorrelationIds approvalCorrelation(UUID sessionId, UUID taskId) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        ).withNewToolCallId();
    }
}
