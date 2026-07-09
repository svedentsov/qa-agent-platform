package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.shared.task.BusySessionException;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Описывает вложенный компонент Task Orchestrator, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaskOrchestrator {

    private static final String E2E_STOP_BEFORE_TASK_STARTED_TRIGGER = "E2E035_STOP_BEFORE_TASK_STARTED";
    private static final Duration E2E_TASK_STARTED_DELAY = Duration.ofSeconds(2);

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
                    AtomicBoolean lifecycleCancelRequested = new AtomicBoolean(false);
                    AtomicBoolean executionCompleted = new AtomicBoolean(false);
                    AtomicBoolean taskStartedEmitted = new AtomicBoolean(false);
                    Mono<Void> lifecycleCancelSignal = taskService.getCancelMono(taskId)
                            .doOnSuccess(ignored -> lifecycleCancelRequested.set(true))
                            .cache();
                    Flux<UniversalResponse> executionStream = handler.handleStream(request, taskId)
                            .doOnComplete(() -> {
                                executionCompleted.set(true);
                                if (!lifecycleCancelRequested.get()) {
                                    taskService.completeTask(taskId).subscribe();
                                }
                            })
                            .doOnError(e -> {
                                if (!lifecycleCancelRequested.get()) {
                                    taskService.failTask(taskId, e).subscribe();
                                }
                            })
                            .doOnCancel(() -> {
                                if (!executionCompleted.get() && !lifecycleCancelRequested.get()) {
                                    taskService.cancel(taskId).subscribe();
                                }
                            });
                    Flux<UniversalResponse> lifecycleAwareExecutionStream = executionStream.publish(shared -> {
                        Flux<UniversalResponse> lifecycleCancellation = lifecycleCancelSignal
                                .takeUntilOther(shared.ignoreElements())
                                .thenMany(Flux.<UniversalResponse>error(new CancellationException("Задача отменена управлением жизненным циклом.")));
                        return Flux.merge(shared, lifecycleCancellation);
                    });
                    Flux<UniversalResponse> taskStarted = Flux.<UniversalResponse>just(new UniversalResponse.TaskStarted(taskId))
                            .doOnNext(ignored -> taskStartedEmitted.set(true));
                    if (isE2eStopBeforeTaskStartedProbe(request)) {
                        taskStarted = taskStarted.delaySubscription(E2E_TASK_STARTED_DELAY);
                    }
                    return Flux.concat(
                            taskStarted,
                            Flux.merge(eventStream, lifecycleAwareExecutionStream)
                    ).doOnCancel(() -> {
                        if (!taskStartedEmitted.get() && !lifecycleCancelRequested.get()) {
                            taskService.cancel(taskId).subscribe();
                        }
                    });
                })
                .onErrorResume(this::handleStreamError);
    }

    private boolean isE2eStopBeforeTaskStartedProbe(UniversalRequest request) {
        return request != null
                && request.query() != null
                && request.query().contains(E2E_STOP_BEFORE_TASK_STARTED_TRIGGER);
    }

    private Flux<UniversalResponse> handleStreamError(Throwable e) {
        Throwable cause = (e.getCause() != null) ? e.getCause() : e;
        if (cause instanceof BusySessionException busySession) {
            return Flux.just(
                    new UniversalResponse.WorkflowTrace(
                            AgentRuntimeTraceEvent.RUNTIME_REJECTED,
                            "Сессия уже выполняет активную задачу; новый обычный запрос отклонен.",
                            Map.of(
                                    "busySession", true,
                                    "policy", busySession.policy(),
                                    "sessionId", busySession.sessionId() == null ? "" : busySession.sessionId().toString(),
                                    "activeTaskId", busySession.activeTaskId() == null ? "" : busySession.activeTaskId().toString(),
                                    "controlCommandsBypassBusyGuard", true
                            )
                    ),
                    new UniversalResponse.Error("Сессия занята: дождитесь завершения активной задачи или используйте управляющую команду.")
            );
        }
        if (cause instanceof CancellationException) {
            log.info("Потоковая задача завершена по запросу отмены: {}", cause.getMessage());
            return Flux.empty();
        }
        if (cause instanceof IOException) {
            log.warn("Соединение разорвано клиентом: {}", cause.getMessage());
            return Flux.empty();
        }
        log.error("Непредвиденная ошибка в потоке: {}", e.getMessage(), cause);
        return Flux.just(new UniversalResponse.Error("Внутренняя ошибка: " + e.getMessage()));
    }
}
