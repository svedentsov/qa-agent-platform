package com.example.ragollama.shared.task;

import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.shared.task.model.AsyncTask;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskLifecycleService {

    private final AsyncTaskRepository taskRepository;

    @Getter
    private static class TaskRecord {
        private final Disposable disposable;
        private final Sinks.Many<UniversalResponse> sink;

        TaskRecord(Disposable disposable) {
            this.disposable = disposable;
            this.sink = Sinks.many().replay().latest();
        }
    }

    private final Cache<UUID, TaskRecord> runningTasks = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(30))
            .build();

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
                    return Mono.just(taskId);
                });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<UUID> registerStreamTask(UUID sessionId) {
        return createNewTask(sessionId)
                .doOnNext(taskId -> {
                    // Для потоковых задач (SSE) мы создаем "пустой" Disposable,
                    // так как подпиской управляет контроллер.
                    // Однако, мы сохраняем запись для возможности emits событий и отмены.
                    runningTasks.put(taskId, new TaskRecord(() -> {}));
                });
    }

    private Mono<UUID> createNewTask(UUID sessionId) {
        AsyncTask taskEntity = AsyncTask.builder()
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        return taskRepository.save(taskEntity)
                .map(AsyncTask::getId)
                .doOnSuccess(id -> log.info("Зарегистрирована новая задача: {}", id));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> completeTask(UUID taskId) {
        return updateTaskStatus(taskId, TaskStatus.COMPLETED, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> failTask(UUID taskId, Throwable error) {
        Throwable cause = (error.getCause() != null) ? error.getCause() : error;
        String message = cause.getMessage() != null ? cause.getMessage() : "Unknown error";
        log.error("Задача {} завершилась с ошибкой: {}", taskId, message);
        return updateTaskStatus(taskId, TaskStatus.FAILED, message);
    }

    private Mono<Void> updateTaskStatus(UUID taskId, TaskStatus status, String errorMessage) {
        return taskRepository.findById(taskId)
                .flatMap(task -> {
                    task.setStatus(status);
                    if (errorMessage != null) {
                        task.setErrorMessage(errorMessage);
                    }
                    return taskRepository.save(task);
                })
                .doOnSuccess(v -> {
                    TaskRecord record = runningTasks.getIfPresent(taskId);
                    if (record != null) {
                        if (status == TaskStatus.FAILED) {
                            record.getSink().tryEmitError(new RuntimeException(errorMessage));
                        } else {
                            record.getSink().tryEmitComplete();
                        }
                        runningTasks.invalidate(taskId);
                    }
                })
                .then();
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
                        TaskRecord record = runningTasks.getIfPresent(taskId);
                        if (record != null) {
                            log.info("Отмена задачи {}: освобождение ресурсов.", taskId);
                            record.getDisposable().dispose();
                            record.getSink().tryEmitError(new CancellationException("Задача отменена пользователем."));
                            runningTasks.invalidate(taskId);
                        }
                    }
                })
                .then();
    }

    @Transactional(readOnly = true)
    public Mono<AsyncTask> getActiveTaskForSession(UUID sessionId) {
        return taskRepository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING);
    }

    public Optional<Flux<UniversalResponse>> getTaskStream(UUID taskId) {
        return Optional.ofNullable(runningTasks.getIfPresent(taskId))
                .map(record -> record.getSink().asFlux());
    }

    public void emitEvent(UUID taskId, UniversalResponse event) {
        Optional.ofNullable(runningTasks.getIfPresent(taskId))
                .ifPresent(record -> record.getSink().tryEmitNext(event));
    }
}
