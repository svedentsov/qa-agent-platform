package com.example.ragollama.orchestration;

import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

/**
 * Сервис, отвечающий за механику выполнения асинхронных и потоковых задач.
 * <p>
 * Он принимает запрос и уже определенный обработчик, управляет жизненным
 * циклом задачи через {@link TaskLifecycleService} и обрабатывает ошибки.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaskOrchestrator {

    private final TaskLifecycleService taskService;

    /**
     * Выполняет задачу в асинхронном режиме "запрос-ответ".
     *
     * @param request Запрос пользователя.
     * @param handler Обработчик, выбранный маршрутизатором.
     * @return Ответ с ID созданной задачи.
     */
    public TaskSubmissionResponse executeAsync(UniversalRequest request, IntentHandler handler) {
        // Явно типизируем CompletableFuture для корректной работы с Mono
        CompletableFuture<UniversalSyncResponse> taskFuture = new CompletableFuture<>();
        UUID taskId = taskService.register(taskFuture, request.sessionId()).block();

        // Mono.fromFuture вернет Mono<UniversalSyncResponse>, который совместим с taskFuture
        Mono.fromFuture(handler.handleSync(request, taskId))
                .doOnSuccess(taskFuture::complete)
                .doOnError(taskFuture::completeExceptionally)
                .subscribe();

        return new TaskSubmissionResponse(taskId);
    }

    /**
     * Выполняет задачу в потоковом режиме (SSE).
     *
     * @param request Запрос пользователя.
     * @param handler Обработчик, выбранный маршрутизатором.
     * @return Поток событий с ответом.
     */
    public Flux<UniversalResponse> executeStream(UniversalRequest request, IntentHandler handler) {
        return taskService.register(new CompletableFuture<Void>(), request.sessionId())
                .flatMapMany(taskId -> {
                    log.info("Запуск потоковой задачи {} для обработчика {}", taskId, handler.getClass().getSimpleName());
                    return Flux.concat(
                                    Flux.just(new UniversalResponse.TaskStarted(taskId)),
                                    handler.handleStream(request, taskId)
                            )
                            .doOnTerminate(() -> taskService.updateTaskStatusOnCompletion(taskId, null).subscribe())
                            .doOnError(e -> taskService.updateTaskStatusOnCompletion(taskId, e).subscribe());
                })
                .onErrorResume(this::handleStreamError);
    }

    private Flux<UniversalResponse> handleStreamError(Throwable e) {
        Throwable cause = (e.getCause() != null) ? e.getCause() : e;
        if (cause instanceof CancellationException || cause instanceof IOException) {
            log.warn("Соединение разорвано клиентом: {}", cause.getMessage());
            return Flux.empty();
        }
        log.error("Непредвиденная ошибка в потоке: {}", e.getMessage(), cause);
        return Flux.just(new UniversalResponse.Error("Внутренняя ошибка: " + e.getMessage()));
    }
}
