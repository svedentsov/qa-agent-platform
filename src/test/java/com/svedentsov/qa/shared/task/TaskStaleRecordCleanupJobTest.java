package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskStaleRecordCleanupJobTest {

    private final AsyncTaskRepository repository = mock(AsyncTaskRepository.class);
    private final TaskLifecycleService lifecycle = mock(TaskLifecycleService.class);
    private final OrphanedTurnRecoveryService turnRecovery = mock(OrphanedTurnRecoveryService.class);
    private final TaskStaleRecordCleanupJob cleanupJob = new TaskStaleRecordCleanupJob(
            repository,
            lifecycle,
            turnRecovery,
            mock(OrchestrationBackgroundProcessSupervisor.class));

    @Test
    void liveAdmissionOwnerIsNeverFailedOrCancelledByUpdatedAtCleanup() {
        AsyncTask stale = staleRunningTask();
        when(repository.findStuckTasks()).thenReturn(Flux.just(stale));
        when(lifecycle.cancelIfOrphaned(stale.getId())).thenReturn(Mono.just(false));
        when(turnRecovery.recoverOutstanding()).thenReturn(Mono.just(0L));

        StepVerifier.create(cleanupJob.cleanupStaleTasks())
                .expectNext(0L)
                .verifyComplete();

        verify(lifecycle).cancelIfOrphaned(stale.getId());
        verify(repository, never()).compareAndSetStatusWithError(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void closesOnlyTaskProvenOrphanedByDurableAdmission() {
        AsyncTask stale = staleRunningTask();
        when(repository.findStuckTasks()).thenReturn(Flux.just(stale));
        when(lifecycle.cancelIfOrphaned(stale.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recover(stale.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recoverOutstanding()).thenReturn(Mono.just(0L));

        StepVerifier.create(cleanupJob.cleanupStaleTasks())
                .expectNext(1L)
                .verifyComplete();

        verify(turnRecovery).recover(stale.getId());
    }

    @Test
    void startupChecksRecentRunningTasksWithoutWaitingForStaleThreshold() {
        AsyncTask recent = AsyncTask.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .status(TaskStatus.RUNNING)
                .updatedAt(OffsetDateTime.now())
                .build();
        when(repository.findStuckTasks()).thenReturn(Flux.just(recent));
        when(lifecycle.cancelIfOrphaned(recent.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recover(recent.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recoverOutstanding()).thenReturn(Mono.just(0L));

        StepVerifier.create(cleanupJob.reconcileOnStartup())
                .expectNext(1L)
                .verifyComplete();

        verify(lifecycle).cancelIfOrphaned(recent.getId());
        verify(turnRecovery).recover(recent.getId());
    }

    @Test
    void periodicReconciliationRechecksRecentTaskAfterItsAdmissionLeaseCanExpire() {
        AsyncTask recent = AsyncTask.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .status(TaskStatus.RUNNING)
                .updatedAt(OffsetDateTime.now())
                .build();
        when(repository.findStuckTasks()).thenReturn(Flux.just(recent));
        when(lifecycle.cancelIfOrphaned(recent.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recover(recent.getId())).thenReturn(Mono.just(true));
        when(turnRecovery.recoverOutstanding()).thenReturn(Mono.just(0L));

        StepVerifier.create(cleanupJob.reconcileOutstandingTasks())
                .expectNext(1L)
                .verifyComplete();

        verify(lifecycle).cancelIfOrphaned(recent.getId());
        verify(turnRecovery).recover(recent.getId());
    }

    private AsyncTask staleRunningTask() {
        return AsyncTask.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .status(TaskStatus.RUNNING)
                .updatedAt(OffsetDateTime.now().minusMinutes(11))
                .build();
    }
}
