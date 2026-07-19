package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskSubmission;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.shared.task.BusySessionException;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Описывает вложенный компонент Task Orchestrator, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
public class TaskOrchestrator {

    private final TaskLifecycleService taskService;
    private final TurnTerminalStateCoordinator terminalStateCoordinator;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;

    @Autowired
    public TaskOrchestrator(
        TaskLifecycleService taskService,
        TurnTerminalStateCoordinator terminalStateCoordinator,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this.taskService = taskService;
        this.terminalStateCoordinator = terminalStateCoordinator;
        this.backgroundSupervisor = backgroundSupervisor;
    }

    public Mono<TaskSubmissionResponse> executeAsync(UniversalRequest request, AssistantIntentHandler handler) {
        return executeAsync(UniversalAssistantContractMapper.toAssistantTurnRequest(request), handler)
                .map(result -> new TaskSubmissionResponse(result.taskId()));
    }

    public Mono<AssistantTaskSubmission> executeAsync(AssistantTurnRequest request, AssistantIntentHandler handler) {
        return taskService.submitTask(
            request.sessionId(),
            taskId -> handler.execute(request, taskId)
        ).map(AssistantTaskSubmission::new);
    }

    public Flux<UniversalResponse> executeStream(UniversalRequest request, AssistantIntentHandler handler) {
        return executeStream(UniversalAssistantContractMapper.toAssistantTurnRequest(request), handler)
                .map(UniversalAssistantContractMapper::toUniversalResponse);
    }

    public Flux<AssistantStreamEvent> executeStream(AssistantTurnRequest request, AssistantIntentHandler handler) {
        return taskService.registerStreamTask(request.sessionId())
            .flatMapMany(taskId -> {
                log.info("Запуск потоковой задачи {} для обработчика {}", taskId, handler.getClass().getSimpleName());
                Flux<AssistantStreamEvent> eventStream = taskService.getTaskStream(taskId)
                    .orElse(Flux.empty())
                    .map(UniversalAssistantContractMapper::toStreamEvent);
                AtomicBoolean lifecycleCancelRequested = new AtomicBoolean(false);
                AtomicBoolean executionCompleted = new AtomicBoolean(false);
                AtomicBoolean taskStartedEmitted = new AtomicBoolean(false);
                AtomicBoolean terminalMarkerCommitted = new AtomicBoolean(false);
                // Transport completion is not a successful domain outcome. A producer must emit
                // an explicit terminal event (Done/Error or a typed runtime-status trace).
                AtomicReference<OutcomeObservation> observedOutcome = new AtomicReference<>();
                Mono<Void> lifecycleCancelSignal = taskService.getCancelMono(taskId)
                    .doOnSuccess(ignored -> lifecycleCancelRequested.set(true))
                    .cache();
                Flux<AssistantStreamEvent> executionStream = handler.streamTurn(request, taskId)
                    .concatMap(event -> {
                        recordOutcome(observedOutcome, event);
                        OutcomeObservation observation = observation(event);
                        if (observation == null || !observation.finalMarker()) {
                            return Mono.just(event);
                        }
                        // The browser treats Done as the boundary after which another turn can
                        // start. Release the durable session lease before exposing that boundary,
                        // otherwise an immediate next turn can race with lifecycle cleanup and
                        // receive a false SESSION_BUSY rejection.
                        return terminalStateCoordinator
                            .terminalize(taskId, observation.outcome(), null)
                            .doOnSuccess(ignored -> terminalMarkerCommitted.set(true))
                            .thenReturn(event);
                    })
                    .doOnComplete(() -> executionCompleted.set(true))
                    .doOnCancel(() -> {
                        if (!executionCompleted.get()
                            && !lifecycleCancelRequested.get()
                            && !terminalMarkerObserved(observedOutcome.get())) {
                            backgroundSupervisor.launch("stream-client-cancel:" + taskId, taskService.cancel(taskId));
                        }
                    });
                Flux<AssistantStreamEvent> lifecycleAwareExecutionStream = executionStream.publish(shared -> {
                        Flux<AssistantStreamEvent> lifecycleCancellation = lifecycleCancelSignal
                            .takeUntilOther(shared.ignoreElements())
                            .thenMany(Flux.<AssistantStreamEvent>error(new CancellationException(
                                    "Задача отменена управлением жизненным циклом.")));
                        return Flux.merge(shared, lifecycleCancellation);
                    })
                    .onErrorResume(error -> {
                        Throwable cause = error.getCause() == null ? error : error.getCause();
                        if (cause instanceof CancellationException
                            && (executionCompleted.get() || lifecycleCancelRequested.get())) {
                            return Flux.empty();
                        }
                        return terminalStateCoordinator
                            .terminalize(taskId, outcome(error), error)
                            .thenMany(Flux.error(error));
                    })
                    .concatWith(Mono.defer(() -> {
                        executionCompleted.set(true);
                        if (lifecycleCancelRequested.get()) {
                            return Mono.empty();
                        }
                        if (terminalMarkerCommitted.get()) {
                            return Mono.empty();
                        }
                        OutcomeObservation observation = observedOutcome.get();
                        TurnOutcome terminalOutcome = observation == null ? null : observation.outcome();
                        return terminalStateCoordinator.terminalize(
                            taskId,
                            terminalOutcome == null ? TurnOutcome.PARTIAL : terminalOutcome,
                            null
                        );
                    }).thenMany(Flux.empty()));
                Flux<AssistantStreamEvent> taskStarted = Flux.<AssistantStreamEvent>just(
                        new AssistantStreamEvent.TaskStarted(taskId))
                    .doOnNext(ignored -> taskStartedEmitted.set(true));
                return Flux.concat(
                    taskStarted,
                    Flux.merge(eventStream, lifecycleAwareExecutionStream)
                ).doOnCancel(() -> {
                    if (!taskStartedEmitted.get() && !lifecycleCancelRequested.get()) {
                        backgroundSupervisor.launch("stream-before-start-cancel:" + taskId, taskService.cancel(taskId));
                    }
                });
            })
            .onErrorResume(this::handleStreamError);
    }

    private void recordOutcome(
        AtomicReference<OutcomeObservation> observed,
        AssistantStreamEvent event
    ) {
        OutcomeObservation next = observation(event);
        if (next == null) {
            return;
        }
        observed.updateAndGet(current -> {
            if (current == null || next.finalMarker()) {
                return next;
            }
            if (current.finalMarker()) {
                return current;
            }
            return new OutcomeObservation(
                TurnOutcome.combine(current.outcome(), next.outcome()),
                false
            );
        });
    }

    /** Returns {@code null} for progress/content events that do not prove an outcome. */
    private OutcomeObservation observation(AssistantStreamEvent event) {
        if (event instanceof AssistantStreamEvent.Error) {
            // A legacy producer can emit an error explanation and then a typed Done marker.
            // Until the stream ends this is therefore a provisional failure.
            return new OutcomeObservation(TurnOutcome.FAILED, false);
        }
        if (event instanceof AssistantStreamEvent.Done done) {
            // The legacy Done marker itself is an explicit successful terminal signal. If the
            // producer supplied a typed status, that status always wins over the message text.
            return new OutcomeObservation(
                done.runtimeStatus() == null
                    ? TurnOutcome.SUCCEEDED
                    : runtimeOutcome(done.runtimeStatus()),
                true
            );
        }
        if (event instanceof AssistantStreamEvent.WorkflowTrace trace) {
            Object rawStatus = trace.details() == null ? null : trace.details().get("runtimeStatus");
            if (rawStatus != null) {
                try {
                    return new OutcomeObservation(
                        TurnOutcome.fromRuntimeStatus(AgentRuntimeStatus.valueOf(
                            rawStatus.toString().trim().toUpperCase(java.util.Locale.ROOT)
                        )),
                        false
                    );
                } catch (IllegalArgumentException ignored) {
                    return new OutcomeObservation(
                        TurnOutcome.fromLegacy(rawStatus.toString()),
                        false
                    );
                }
            }
        }
        return null;
    }

    private record OutcomeObservation(TurnOutcome outcome, boolean finalMarker) {
    }

    private boolean terminalMarkerObserved(OutcomeObservation observation) {
        return observation != null && observation.finalMarker();
    }

    private TurnOutcome runtimeOutcome(AssistantRuntimeStatus status) {
        return switch (status) {
            case COMPLETED -> TurnOutcome.SUCCEEDED;
            case PENDING_APPROVAL -> TurnOutcome.PENDING_APPROVAL;
            case CONTROLLED_STOP -> TurnOutcome.CONTROLLED_STOP;
            case PROVIDER_ERROR -> TurnOutcome.PROVIDER_ERROR;
            case BUDGET_EXHAUSTED -> TurnOutcome.BUDGET_EXHAUSTED;
            case TIMEOUT -> TurnOutcome.TIMED_OUT;
            case CANCELLED -> TurnOutcome.CANCELLED;
            case INCOMPLETE -> TurnOutcome.PARTIAL;
            case FAILED -> TurnOutcome.FAILED;
        };
    }

    private TurnOutcome outcome(Throwable error) {
        Throwable cause = error != null && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof CancellationException || cause instanceof IOException) {
            return TurnOutcome.CANCELLED;
        }
        if (cause instanceof java.util.concurrent.TimeoutException) {
            return TurnOutcome.TIMED_OUT;
        }
        return TurnOutcome.FAILED;
    }

    private Flux<AssistantStreamEvent> handleStreamError(Throwable e) {
        Throwable cause = (e.getCause() != null) ? e.getCause() : e;
        if (cause instanceof BusySessionException busySession) {
            return Flux.just(
                new AssistantStreamEvent.WorkflowTrace(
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
                UniversalAssistantContractMapper.toStreamEvent(OrchestrationErrorFactory.of(
                    com.svedentsov.qa.assistant.contract.AssistantErrorCode.CONFLICT,
                    "Сессия занята: дождитесь завершения активной задачи или используйте управляющую команду."
                ))
            );
        }
        if (cause instanceof CancellationException) {
            log.info("Потоковая задача завершена по запросу отмены: {}",
                AgentRuntimeLogSanitizer.errorSummary(cause));
            return Flux.empty();
        }
        if (cause instanceof IOException) {
            log.warn("Соединение разорвано клиентом: {}",
                AgentRuntimeLogSanitizer.errorSummary(cause));
            return Flux.empty();
        }
        log.error("Непредвиденная ошибка в потоке: {}", AgentRuntimeLogSanitizer.errorSummary(cause));
        return Flux.just(UniversalAssistantContractMapper.toStreamEvent(
                OrchestrationErrorFactory.from(e)));
    }
}
