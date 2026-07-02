package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.orchestration.runtime.AgentSessionLifecycleService;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TaskLifecycleServiceTest {

    private final AsyncTaskRepository repository = mock(AsyncTaskRepository.class);
    private final AgentSessionLifecycleService lifecycleService = new AgentSessionLifecycleService(null);
    private final TaskLifecycleService service = new TaskLifecycleService(repository, lifecycleService);

    @Test
    void registerStreamTaskQueuesBehindBusySessionAndStartsAfterActiveTaskCompletes() {
        UUID sessionId = UUID.randomUUID();
        UUID activeTaskId = UUID.randomUUID();
        UUID queuedTaskId = UUID.randomUUID();
        AsyncTask activeTask = AsyncTask.builder()
                .id(activeTaskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();

        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.just(activeTask));
        when(repository.findById(activeTaskId)).thenReturn(Mono.just(activeTask));
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            if (task.getId() == null) {
                task.setId(queuedTaskId);
            }
            return Mono.just(task);
        });

        StepVerifier.create(service.registerStreamTask(sessionId))
                .then(() -> service.completeTask(activeTaskId).subscribe())
                .expectNext(queuedTaskId)
                .verifyComplete();

        assertThat(service.snapshotQueuedStreamTaskCount(sessionId)).isZero();
    }

    @Test
    void registerStreamTaskReservesSessionWhileFirstStreamTaskIsBeingCreated() {
        UUID sessionId = UUID.randomUUID();
        UUID firstTaskId = UUID.randomUUID();
        UUID secondTaskId = UUID.randomUUID();
        AtomicInteger createdTasks = new AtomicInteger();
        AtomicReference<UUID> firstResult = new AtomicReference<>();
        AsyncTask firstTask = AsyncTask.builder()
                .id(firstTaskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();

        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.empty());
        when(repository.findById(firstTaskId)).thenReturn(Mono.just(firstTask));
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            if (task.getId() == null) {
                int index = createdTasks.incrementAndGet();
                task.setId(index == 1 ? firstTaskId : secondTaskId);
                return (index == 1 ? Mono.delay(Duration.ofMillis(50)) : Mono.just(0L)).thenReturn(task);
            }
            return Mono.just(task);
        });

        service.registerStreamTask(sessionId).subscribe(firstResult::set);

        StepVerifier.create(service.registerStreamTask(sessionId))
                .then(() -> assertThat(service.snapshotQueuedStreamTaskCount(sessionId)).isEqualTo(1))
                .thenAwait(Duration.ofMillis(80))
                .then(() -> {
                    assertThat(firstResult.get()).isEqualTo(firstTaskId);
                    service.completeTask(firstTaskId).subscribe();
                })
                .expectNext(secondTaskId)
                .verifyComplete();

        assertThat(createdTasks).hasValue(2);
        assertThat(service.snapshotQueuedStreamTaskCount(sessionId)).isZero();
    }

    @Test
    void registerStreamTaskRejectsQueueOverflow() {
        UUID sessionId = UUID.randomUUID();
        UUID activeTaskId = UUID.randomUUID();
        AsyncTask activeTask = AsyncTask.builder()
                .id(activeTaskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();

        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.just(activeTask));

        for (int index = 0; index < 20; index++) {
            service.registerStreamTask(sessionId).subscribe(ignored -> {
            }, ignored -> {
            });
        }

        StepVerifier.create(service.registerStreamTask(sessionId))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(BusySessionException.class);
                    assertThat(((BusySessionException) error).policy()).isEqualTo("FIFO_QUEUE_OVERFLOW");
                })
                .verify();

        assertThat(service.clearQueuedStreamTasks(sessionId, "test cleanup")).isEqualTo(20);
    }

    @Test
    void cancelClearsQueuedStreamTasks() {
        UUID sessionId = UUID.randomUUID();
        UUID activeTaskId = UUID.randomUUID();
        AsyncTask activeTask = AsyncTask.builder()
                .id(activeTaskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();

        when(repository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)).thenReturn(Mono.just(activeTask));
        when(repository.findById(activeTaskId)).thenReturn(Mono.just(activeTask));
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.registerStreamTask(sessionId))
                .then(() -> service.cancel(activeTaskId).subscribe())
                .expectError(CancellationException.class)
                .verify();

        assertThat(service.snapshotQueuedStreamTaskCount(sessionId)).isZero();
    }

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

        when(repository.findById(taskId)).thenReturn(Mono.just(task));
        when(repository.save(any(AsyncTask.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.cancel(taskId))
                .verifyComplete();

        assertThat(lifecycleService.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.CANCELLED);
    }
}
