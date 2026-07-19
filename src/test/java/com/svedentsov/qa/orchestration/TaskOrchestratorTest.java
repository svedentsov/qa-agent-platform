package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.shared.task.BusySessionException;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Answers;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskOrchestratorTest {

    @Mock
    private TaskLifecycleService taskService;

    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private HandlerDouble handler;

    private abstract static class HandlerDouble implements AssistantIntentHandler {

        abstract Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId);

        @Override
        public QueryIntent intent() {
            return QueryIntent.UNKNOWN;
        }

        @Override
        public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
            return Mono.empty();
        }

        @Override
        public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
            return handleStream(UniversalAssistantContractMapper.toUniversalRequest(request), taskId)
                .map(UniversalAssistantContractMapper::toStreamEvent);
        }
    }

    @Test
    void executeStreamRejectsNormalTextWhenSessionIsBusy() {
        UUID sessionId = UUID.randomUUID();
        UUID activeTaskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "second question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );

        when(taskService.registerStreamTask(sessionId))
                .thenReturn(Mono.error(new BusySessionException(sessionId, activeTaskId, "REJECT")));

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals(AgentRuntimeTraceEvent.RUNTIME_REJECTED)
                        && Boolean.TRUE.equals(trace.details().get("busySession"))
                        && trace.details().get("activeTaskId").equals(activeTaskId.toString())
                        && Boolean.TRUE.equals(trace.details().get("controlCommandsBypassBusyGuard")))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().contains("Сессия занята"))
                .verifyComplete();

        verify(handler, never()).handleStream(any(), any());
    }

    @Test
    void contentOnlyStreamIsPartialAndCannotCompleteLifecycleAsSuccess() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.failTaskAfterTerminalResponse(eq(taskId), any()))
                .thenReturn(Mono.fromRunnable(eventSink::tryEmitComplete));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.just((UniversalResponse) new UniversalResponse.Content("done"))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("done"))
                .verifyComplete();

        verify(taskService).failTaskAfterTerminalResponse(eq(taskId), any());
        verify(taskService, never()).completeTask(taskId);
        verify(taskService, never()).cancel(taskId);
    }

    @Test
    void explicitDoneMarkerCompletesLifecycleAsSuccess() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.completeTask(taskId)).thenReturn(Mono.fromRunnable(eventSink::tryEmitComplete));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.just((UniversalResponse) new UniversalResponse.Done("done"))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted)
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.message().equals("done"))
                .verifyComplete();

        verify(taskService).completeTask(taskId);
        verify(taskService, never()).failTaskAfterTerminalResponse(eq(taskId), any());
    }

    @Test
    void doneIsTerminalizedBeforeEmissionAndClientCancellationDoesNotScheduleTaskCancellation() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.completeTask(taskId)).thenReturn(Mono.empty());
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(Flux.concat(
                Flux.just((UniversalResponse) new UniversalResponse.Done("done")),
                Flux.never()
        ));

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler), 1)
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted)
                .thenRequest(1)
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.message().equals("done"))
                .thenCancel()
                .verify();

        verify(taskService, never()).cancel(taskId);
        verify(taskService).completeTask(taskId);
    }

    @Test
    void errorContentTerminalizesTaskAsFailureInsteadOfSuccess() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.failTaskAfterTerminalResponse(eq(taskId), any()))
                .thenReturn(Mono.fromRunnable(eventSink::tryEmitComplete));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.just((UniversalResponse) OrchestrationErrorFactory.of(
                        com.svedentsov.qa.assistant.contract.AssistantErrorCode.PROVIDER_FAILURE,
                        "Provider failed."
                ))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted)
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().equals("Provider failed.")
                        && error.code() == com.svedentsov.qa.assistant.contract.AssistantErrorCode.PROVIDER_FAILURE
                        && error.retryable()
                        && error.diagnosticReference().startsWith("assistant-error-"))
                .verifyComplete();

        verify(taskService).failTaskAfterTerminalResponse(eq(taskId), any());
        verify(taskService, never()).completeTask(taskId);
    }

    @Test
    void typedDoneOutcomeOverridesEarlierProvisionalErrorEvent() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.markTaskTimedOut(taskId))
                .thenReturn(Mono.fromRunnable(eventSink::tryEmitComplete));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(Flux.just(
                OrchestrationErrorFactory.of(
                        com.svedentsov.qa.assistant.contract.AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                        "provider timed out"
                ),
                new UniversalResponse.Done("timed out", AgentRuntimeStatus.TIMEOUT)
        ));

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted)
                .expectNextMatches(event -> event instanceof UniversalResponse.Error)
                .expectNextMatches(event -> event instanceof UniversalResponse.Done done
                        && done.runtimeStatus() == AgentRuntimeStatus.TIMEOUT)
                .verifyComplete();

        verify(taskService).markTaskTimedOut(taskId);
        verify(taskService, never()).completeTask(taskId);
        verify(taskService, never()).failTaskAfterTerminalResponse(eq(taskId), any());
    }

    @Test
    void executeStreamPropagatesClientCancelToHandlerStream() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        AtomicBoolean handlerCancelled = new AtomicBoolean(false);
        CountDownLatch taskCancelLatch = new CountDownLatch(1);

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(Flux.empty()));
        when(taskService.getCancelMono(taskId)).thenReturn(Mono.never());
        when(taskService.cancel(taskId)).thenReturn(Mono.fromRunnable(taskCancelLatch::countDown));
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.concat(
                        Flux.just((UniversalResponse) new UniversalResponse.Content("partial answer")),
                        Flux.never()
                ).doOnCancel(() -> handlerCancelled.set(true))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .thenCancel()
                .verify();

        assertTrue(handlerCancelled.get());
        assertTrue(taskCancelLatch.await(2, TimeUnit.SECONDS));
        verify(taskService).cancel(taskId);
        verify(taskService, never()).completeTask(taskId);
    }

    @Test
    void executeStreamCancelsHandlerWhenLifecycleCancelSignalFires() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        AtomicBoolean handlerCancelled = new AtomicBoolean(false);
        Sinks.Empty<Void> cancelSignal = Sinks.empty();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(Flux.empty()));
        when(taskService.getCancelMono(taskId)).thenReturn(cancelSignal.asMono());
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.concat(
                        Flux.just((UniversalResponse) new UniversalResponse.Content("partial answer")),
                        Flux.<UniversalResponse>never()
                ).doOnCancel(() -> handlerCancelled.set(true))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .then(() -> cancelSignal.tryEmitEmpty())
                .verifyComplete();

        assertTrue(handlerCancelled.get());
        verify(taskService, never()).completeTask(taskId);
        verify(taskService, never()).failTask(eq(taskId), any());
    }

    @Test
    void executeStreamCancelsInterruptibleBlockingProviderWhenLifecycleCancelFires() throws InterruptedException {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "simulate provider blocking transport stress",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        AtomicBoolean handlerCancelled = new AtomicBoolean(false);
        CountDownLatch providerStarted = new CountDownLatch(1);
        Sinks.Empty<Void> cancelSignal = Sinks.empty();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(Flux.empty()));
        when(taskService.getCancelMono(taskId)).thenReturn(cancelSignal.asMono());
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Mono.fromCallable(() -> {
                            providerStarted.countDown();
                            Thread.sleep(10_000);
                            return (UniversalResponse) new UniversalResponse.Content("late provider answer");
                        })
                        .subscribeOn(Schedulers.boundedElastic())
                        .flux()
                        .doOnCancel(() -> handlerCancelled.set(true))
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .then(() -> {
                    try {
                        assertTrue(providerStarted.await(1, TimeUnit.SECONDS));
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(error);
                    }
                    cancelSignal.tryEmitEmpty();
                })
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertTrue(handlerCancelled.get());
        verify(taskService, never()).completeTask(taskId);
        verify(taskService, never()).failTask(eq(taskId), any());
    }

    @Test
    void executeStreamTreatsLifecycleCancellationEventAsExpectedCompletion() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "question",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                null
        );
        Sinks.Many<UniversalResponse> eventSink = Sinks.many().replay().all();
        Sinks.Empty<Void> cancelSignal = Sinks.empty();

        when(taskService.registerStreamTask(sessionId)).thenReturn(Mono.just(taskId));
        when(taskService.getTaskStream(taskId)).thenReturn(Optional.of(eventSink.asFlux()));
        when(taskService.getCancelMono(taskId)).thenReturn(cancelSignal.asMono());
        when(handler.handleStream(eq(request), eq(taskId))).thenReturn(
                Flux.concat(
                        Flux.just((UniversalResponse) new UniversalResponse.Content("partial answer")),
                        Flux.<UniversalResponse>never()
                )
        );

        TaskOrchestrator orchestrator = new TaskOrchestrator(
                taskService,
                new TurnTerminalStateCoordinator(taskService),
                new OrchestrationBackgroundProcessSupervisor());

        StepVerifier.create(orchestrator.executeStream(request, handler))
                .expectNextMatches(event -> event instanceof UniversalResponse.TaskStarted started
                        && started.taskId().equals(taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.Content content
                        && content.text().equals("partial answer"))
                .then(() -> {
                    cancelSignal.tryEmitEmpty();
                    eventSink.tryEmitError(new CancellationException("cancelled by runtime control"));
                })
                .verifyComplete();

        verify(taskService, never()).completeTask(taskId);
        verify(taskService, never()).failTask(eq(taskId), any());
    }
}
