package com.svedentsov.qa.shared.task;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentSessionLifecycleService;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskLifecycleService {

    private static final int MAX_QUEUED_STREAM_TASKS_PER_SESSION = 20;
    private static final UUID TASK_CREATION_IN_PROGRESS = new UUID(0L, 0L);

    private final AsyncTaskRepository taskRepository;
    private final AgentSessionLifecycleService sessionLifecycleService;

    @Getter
    private static class TaskRecord {
        private final Disposable disposable;
        private final Sinks.Many<UniversalResponse> sink;
        private final Sinks.One<Void> cancellationSink;

        TaskRecord(Disposable disposable) {
            this.disposable = disposable;
            this.sink = Sinks.many().replay().all();
            this.cancellationSink = Sinks.one();
        }

        void cancel() {
            cancellationSink.tryEmitEmpty();
        }
    }

    private final Cache<UUID, TaskRecord> runningTasks = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(30))
            .build();

    private final Cache<UUID, List<UniversalResponse>> recentTaskEvents = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(30))
            .build();

    private final ConcurrentMap<UUID, Queue<Sinks.One<UUID>>> queuedStreamTasks = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UUID> activeStreamTasksBySession = new ConcurrentHashMap<>();

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<UUID> submitTask(UUID sessionId, Function<UUID, Mono<?>> taskFactory) {
        return getActiveTaskForSession(sessionId)
                .flatMap(staleTask -> {
                    log.warn("Сессия {}: отмена предыдущей активной задачи {}.", sessionId, staleTask.getId());
                    return cancel(staleTask.getId());
                })
                .then(createNewTask(sessionId))
                .flatMap(taskId -> {
                    Mono<?> taskMono = taskFactory.apply(taskId);
                    Disposable disposable = taskMono
                            .doOnSuccess(r -> completeTask(taskId).subscribe())
                            .doOnError(e -> failTask(taskId, e).subscribe())
                            .subscribe();

                    runningTasks.put(taskId, new TaskRecord(disposable));
                    sessionLifecycleService.markRunning(sessionId, taskId);
                    return Mono.just(taskId);
                });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<UUID> registerStreamTask(UUID sessionId) {
        return Mono.defer(() -> {
            if (sessionId == null) {
                return createRunningStreamTask(null);
            }
            UUID inMemoryActiveTaskId = activeStreamTasksBySession.get(sessionId);
            if (inMemoryActiveTaskId != null) {
                return enqueueStreamTask(sessionId, inMemoryActiveTaskId);
            }
            UUID reservation = activeStreamTasksBySession.putIfAbsent(sessionId, TASK_CREATION_IN_PROGRESS);
            if (reservation != null) {
                return enqueueStreamTask(sessionId, reservation);
            }
            return getActiveTaskForSession(sessionId)
                    .flatMap(activeTask -> {
                        activeStreamTasksBySession.put(sessionId, activeTask.getId());
                        return enqueueStreamTask(sessionId, activeTask.getId());
                    })
                    .switchIfEmpty(Mono.defer(() -> createRunningStreamTask(sessionId)))
                    .doOnError(error -> activeStreamTasksBySession.remove(sessionId, TASK_CREATION_IN_PROGRESS));
        });
    }

    private Mono<UUID> createRunningStreamTask(UUID sessionId) {
        return createNewTask(sessionId)
                .doOnNext(taskId -> {
                    runningTasks.put(taskId, new TaskRecord(() -> {
                    }));
                    if (sessionId != null) {
                        activeStreamTasksBySession.put(sessionId, taskId);
                    }
                    sessionLifecycleService.markRunning(sessionId, taskId);
                });
    }

    private Mono<UUID> enqueueStreamTask(UUID sessionId, UUID activeTaskId) {
        Queue<Sinks.One<UUID>> queue = queuedStreamTasks.computeIfAbsent(sessionId, ignored -> new ConcurrentLinkedQueue<>());
        if (queue.size() >= MAX_QUEUED_STREAM_TASKS_PER_SESSION) {
            UUID reportedActiveTaskId = TASK_CREATION_IN_PROGRESS.equals(activeTaskId) ? null : activeTaskId;
            return Mono.error(new BusySessionException(sessionId, reportedActiveTaskId, "FIFO_QUEUE_OVERFLOW"));
        }
        Sinks.One<UUID> sink = Sinks.one();
        queue.offer(sink);
        return sink.asMono();
    }

    private Mono<UUID> createNewTask(UUID sessionId) {
        AsyncTask taskEntity = AsyncTask.builder()
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        return taskRepository.save(taskEntity)
                .map(AsyncTask::getId)
                .doOnNext(id -> recentTaskEvents.put(id, new CopyOnWriteArrayList<>()))
                .doOnSuccess(id -> log.info("Зарегистрирована новая задача: {}", id));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> completeTask(UUID taskId) {
        return updateTaskStatus(taskId, TaskStatus.COMPLETED, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> failTask(UUID taskId, Throwable error) {
        Throwable cause = (error.getCause() != null) ? error.getCause() : error;
        String message = cause.getMessage() != null ? cause.getMessage() : "Неизвестная ошибка";
        boolean recoverable = "AgentRuntimeRecoverableException".equals(cause.getClass().getSimpleName());
        if (recoverable) {
            log.warn("Задача {} остановлена на восстанавливаемой контрольной точке: {}", taskId, message);
        } else {
            log.error("Задача {} завершилась с ошибкой: {}", taskId, message);
        }
        return updateTaskStatus(taskId, TaskStatus.FAILED, message, recoverable);
    }

    private Mono<Void> updateTaskStatus(UUID taskId, TaskStatus status, String errorMessage) {
        return updateTaskStatus(taskId, status, errorMessage, false);
    }

    private Mono<Void> updateTaskStatus(UUID taskId, TaskStatus status, String errorMessage, boolean recoverableFailure) {
        return taskRepository.findById(taskId)
                .flatMap(task -> {
                    task.setStatus(status);
                    if (errorMessage != null) {
                        task.setErrorMessage(errorMessage);
                    }
                    return taskRepository.save(task);
                })
                .doOnSuccess(task -> {
                    if (task != null && task.getSessionId() != null) {
                        if (status == TaskStatus.COMPLETED) {
                            sessionLifecycleService.markCompleted(task.getSessionId(), taskId);
                        } else if (status == TaskStatus.FAILED) {
                            sessionLifecycleService.markFailed(task.getSessionId(), taskId, recoverableFailure, errorMessage);
                        }
                    }
                    TaskRecord record = runningTasks.getIfPresent(taskId);
                    if (record != null) {
                        if (status == TaskStatus.FAILED && !recoverableFailure) {
                            record.getSink().tryEmitError(new RuntimeException(errorMessage));
                        } else {
                            record.getSink().tryEmitComplete();
                        }
                        runningTasks.invalidate(taskId);
                    }
                    if (task != null && task.getSessionId() != null) {
                        activeStreamTasksBySession.remove(task.getSessionId(), taskId);
                        startNextQueuedStreamTask(task.getSessionId());
                        return;
                    }
                    if (task != null && task.getSessionId() != null && status != TaskStatus.CANCELLED) {
                        if (task.getSessionId() != null) {
                            clearQueuedStreamTasks(task.getSessionId(), "Задача отменена, ожидающие сообщения очищены.");
                            return;
                        }
                        activeStreamTasksBySession.remove(task.getSessionId(), taskId);
                        startNextQueuedStreamTask(task.getSessionId());
                        return;
                    }
                    if (task != null && task.getSessionId() != null) {
                        clearQueuedStreamTasks(task.getSessionId(), "Задача отменена, ожидающие сообщения очищены.");
                    }
                })
                .then();
    }

    public int clearQueuedStreamTasks(UUID sessionId, String reason) {
        if (sessionId == null) {
            return 0;
        }
        Queue<Sinks.One<UUID>> queue = queuedStreamTasks.remove(sessionId);
        if (queue == null) {
            return 0;
        }
        int cleared = 0;
        Sinks.One<UUID> sink;
        CancellationException cancellation = new CancellationException(
                reason == null || reason.isBlank() ? "Очередь сообщений очищена." : reason
        );
        while ((sink = queue.poll()) != null) {
            sink.tryEmitError(cancellation);
            cleared++;
        }
        return cleared;
    }

    @Transactional
    public Mono<Void> cancel(UUID taskId) {
        return taskRepository.findById(taskId)
                .filter(task -> task.getStatus() == TaskStatus.RUNNING)
                .flatMap(task -> {
                    task.setStatus(TaskStatus.CANCELLED);
                    return taskRepository.save(task);
                })
                .doOnSuccess(task -> {
                    if (task != null) {
                        sessionLifecycleService.markCancelled(task.getSessionId(), taskId);
                        TaskRecord record = runningTasks.getIfPresent(taskId);
                        if (record != null) {
                            log.info("Отмена задачи {}: освобождение ресурсов.", taskId);
                            record.cancel();
                            record.getDisposable().dispose();
                            record.getSink().tryEmitError(new CancellationException("Задача отменена пользователем."));
                            runningTasks.invalidate(taskId);
                        }
                        startNextQueuedStreamTask(task.getSessionId());
                    }
                })
                .then();
    }

    private void startNextQueuedStreamTask(UUID sessionId) {
        if (sessionId == null) {
            return;
        }
        AgentSessionLifecycleService.AgentSessionLifecycleState lifecycleState = sessionLifecycleService.snapshot(sessionId);
        if (lifecycleState != null
                && lifecycleState.status() == AgentSessionLifecycleService.AgentSessionStatus.CANCELLED) {
            clearQueuedStreamTasks(sessionId, "Задача отменена, ожидающие сообщения очищены.");
            return;
        }
        Queue<Sinks.One<UUID>> queue = queuedStreamTasks.get(sessionId);
        if (queue == null) {
            return;
        }
        Sinks.One<UUID> next = queue.poll();
        if (queue.isEmpty()) {
            queuedStreamTasks.remove(sessionId, queue);
        }
        if (next == null) {
            return;
        }
        createRunningStreamTask(sessionId)
                .subscribe(
                        taskId -> next.tryEmitValue(taskId),
                        next::tryEmitError
                );
    }

    @Transactional(readOnly = true)
    public Mono<AsyncTask> getActiveTaskForSession(UUID sessionId) {
        return taskRepository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING);
    }

    @Transactional(readOnly = true)
    public Mono<TaskStatus> getTaskStatus(UUID taskId) {
        return taskRepository.findById(taskId)
                .map(AsyncTask::getStatus);
    }

    public int snapshotQueuedStreamTaskCount(UUID sessionId) {
        Queue<Sinks.One<UUID>> queue = sessionId == null ? null : queuedStreamTasks.get(sessionId);
        return queue == null ? 0 : queue.size();
    }

    public Optional<Flux<UniversalResponse>> getTaskStream(UUID taskId) {
        return Optional.ofNullable(runningTasks.getIfPresent(taskId))
                .map(record -> record.getSink().asFlux());
    }

    public Mono<Void> getCancelMono(UUID taskId) {
        return Optional.ofNullable(runningTasks.getIfPresent(taskId))
                .map(record -> record.getCancellationSink().asMono())
                .orElse(Mono.never());
    }

    public void emitEvent(UUID taskId, UniversalResponse event) {
        recentTaskEvents.asMap()
                .computeIfAbsent(taskId, ignored -> new CopyOnWriteArrayList<>())
                .add(event);
        Optional.ofNullable(runningTasks.getIfPresent(taskId))
                .ifPresent(record -> {
                    record.getSink().tryEmitNext(event);
                });
    }

    public List<UniversalResponse.WorkflowTrace> workflowTraceEvents(UUID taskId) {
        List<UniversalResponse> events = recentTaskEvents.getIfPresent(taskId);
        if (events == null || events.isEmpty()) {
            return List.of();
        }
        return events.stream()
                .filter(UniversalResponse.WorkflowTrace.class::isInstance)
                .map(UniversalResponse.WorkflowTrace.class::cast)
                .toList();
    }
}
