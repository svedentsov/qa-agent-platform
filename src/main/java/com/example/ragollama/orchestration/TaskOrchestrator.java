package com.example.ragollama.orchestration;

import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.concurrent.CancellationException;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskOrchestrator {

    private final TaskLifecycleService taskService;

    public Mono<TaskSubmissionResponse> executeAsync(UniversalRequest request, IntentHandler handler) {
        return taskService.submitTask(
                request.sessionId(),
                taskId -> handler.handleSync(request, taskId)
        ).map(TaskSubmissionResponse::new);
    }

    public Flux<UniversalResponse> executeStream(UniversalRequest request, IntentHandler handler) {
        return taskService.registerStreamTask(request.sessionId())
                .flatMapMany(taskId -> {
                    log.info("Запуск потоковой задачи {} для обработчика {}", taskId, handler.getClass().getSimpleName());
                    Flux<UniversalResponse> eventStream = taskService.getTaskStream(taskId)
                            .orElse(Flux.empty());
                    Flux<UniversalResponse> executionStream = handler.handleStream(request, taskId)
                            .doOnComplete(() -> taskService.completeTask(taskId).subscribe())
                            .doOnError(e -> taskService.failTask(taskId, e).subscribe())
                            .doOnCancel(() -> taskService.cancel(taskId).subscribe());
                    return Flux.merge(
                            Flux.just(new UniversalResponse.TaskStarted(taskId)),
                            eventStream,
                            executionStream
                    );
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
