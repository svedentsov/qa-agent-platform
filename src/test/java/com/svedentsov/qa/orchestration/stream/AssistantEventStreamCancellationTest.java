package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantEventStreamCancellationTest {

    @Test
    void ownerCancelsTheExactNonTerminalClientTurn() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, 3, false);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AsyncTask activeTask = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(repository.findOwnedByCommand(commandId, "owner-1", sessionId)).thenReturn(Mono.just(cursor));
        when(taskLifecycleService.getActiveTaskForSession(sessionId)).thenReturn(Mono.just(activeTask));
        when(taskLifecycleService.cancel(taskId)).thenReturn(Mono.empty());
        when(repository.append(
                eq(cursor), eq(sessionId), eq("CONTROL"), eq("completed"),
                any(AssistantEventPayload.class), eq(true), eq(AssistantTurnOutcome.CANCELLED)
        )).thenReturn(Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(), commandId, 4, "completed", "{}", true
        )));

        StepVerifier.create(service(repository, taskLifecycleService).cancel(commandId, sessionId, identity("owner-1")))
                .verifyComplete();

        ArgumentCaptor<AssistantEventPayload> payload = ArgumentCaptor.forClass(AssistantEventPayload.class);
        verify(repository).append(
                eq(cursor), eq(sessionId), eq("CONTROL"), eq("completed"),
                payload.capture(), eq(true), eq(AssistantTurnOutcome.CANCELLED)
        );
        assertThat(payload.getValue()).isEqualTo(new AssistantEventPayload.Completed(
                "Generation stopped by the user.",
                AssistantTurnOutcome.CANCELLED
        ));
        verify(taskLifecycleService).cancel(taskId);
    }

    @Test
    void foreignOwnerOrSessionCannotCancelAKnownClientTurn() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(repository.findOwnedByCommand(commandId, "foreign-owner", sessionId)).thenReturn(Mono.empty());

        StepVerifier.create(service(repository).cancel(commandId, sessionId, identity("foreign-owner")))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                })
                .verify();

        verify(repository, never()).append(any(), any(), any(), any(), any(), any(Boolean.class), any());
    }

    @Test
    void cancellationWaitsForAClientTurnRegistrationThatIsStillCommitting() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, 0, false);
        AtomicInteger lookupSubscriptions = new AtomicInteger();
        when(repository.findOwnedByCommand(commandId, "owner-1", sessionId))
                .thenReturn(Mono.defer(() -> lookupSubscriptions.getAndIncrement() == 0
                        ? Mono.empty()
                        : Mono.just(cursor)));
        when(repository.append(
                eq(cursor), eq(sessionId), eq("CONTROL"), eq("completed"),
                any(AssistantEventPayload.class), eq(true), eq(AssistantTurnOutcome.CANCELLED)
        )).thenReturn(Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(), commandId, 1, "completed", "{}", true
        )));

        StepVerifier.create(service(repository).cancel(commandId, sessionId, identity("owner-1")))
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        verify(repository).append(
                eq(cursor), eq(sessionId), eq("CONTROL"), eq("completed"),
                any(AssistantEventPayload.class), eq(true), eq(AssistantTurnOutcome.CANCELLED)
        );
    }

    @Test
    void cancellationWaitsForTheLifecycleTaskThatIsStillRegistering() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, 0, false);
        AsyncTask activeTask = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        AtomicInteger taskLookupSubscriptions = new AtomicInteger();
        when(repository.findOwnedByCommand(commandId, "owner-1", sessionId)).thenReturn(Mono.just(cursor));
        when(repository.append(
                eq(cursor), eq(sessionId), eq("CONTROL"), eq("completed"),
                any(AssistantEventPayload.class), eq(true), eq(AssistantTurnOutcome.CANCELLED)
        )).thenReturn(Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(), commandId, 1, "completed", "{}", true
        )));
        when(taskLifecycleService.getActiveTaskForSession(sessionId))
                .thenReturn(Mono.defer(() -> taskLookupSubscriptions.getAndIncrement() == 0
                        ? Mono.empty()
                        : Mono.just(activeTask)));
        when(taskLifecycleService.cancel(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(service(repository, taskLifecycleService)
                        .cancel(commandId, sessionId, identity("owner-1")))
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertThat(taskLookupSubscriptions).hasValue(2);
        verify(taskLifecycleService).cancel(taskId);
    }

    @Test
    void alreadyTerminalTurnIsNotRewritten() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, 4, true);
        when(repository.findOwnedByCommand(commandId, "owner-1", sessionId)).thenReturn(Mono.just(cursor));

        StepVerifier.create(service(repository).cancel(commandId, sessionId, identity("owner-1")))
                .verifyComplete();

        verify(repository, never()).append(any(), any(), any(), any(), any(), any(Boolean.class), any());
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void durableCancellationTerminalCancelsTheDetachedExecutionPublisher() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        AssistantTurnPort assistantTurnPort = mock(AssistantTurnPort.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, -1, false);
        AssistantTurnRequest request = new AssistantTurnRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, AssistantInteractionMode.AGENT, commandId
        );
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean sourceCancelled = new AtomicBoolean(false);
        when(authorization.captureLease(any(), any()))
                .thenReturn(Mono.just(mock(com.svedentsov.qa.iam.security.BackgroundAuthorizationLease.class)));
        when(repository.isSessionOwnedBy(sessionId, "qa")).thenReturn(Mono.just(true));
        when(repository.createOrLoad(eq(commandId), eq(commandId), eq(sessionId), eq("owner-1"), any()))
                .thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));
        when(repository.isCancelled(commandId)).thenAnswer(ignored -> Mono.just(cancelled.get()));
        when(repository.isTerminal(commandId)).thenAnswer(ignored -> Mono.just(cancelled.get()));
        when(assistantTurnPort.stream(request)).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                Flux.<AssistantStreamEvent>never().doOnCancel(() -> sourceCancelled.set(true))
        ));
        AssistantEventStreamService service = new AssistantEventStreamService(
                assistantTurnPort,
                repository,
                mock(TurnJournalQueryService.class),
                supervisor,
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(),
                authorization,
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                mock(TaskLifecycleService.class)
        );

        StepVerifier.create(service.start(request, identity("owner-1")))
                .expectNext(cursor)
                .verifyComplete();
        ArgumentCaptor<Mono> execution = ArgumentCaptor.forClass(Mono.class);
        verify(supervisor).launch(any(), execution.capture(), any());

        StepVerifier.create((Mono<Void>) execution.getValue())
                .then(() -> cancelled.set(true))
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertThat(sourceCancelled).isTrue();
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void slowDurableCancellationPollDoesNotOverflowWhileExecutionIsIdle() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        AssistantTurnPort assistantTurnPort = mock(AssistantTurnPort.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, -1, false);
        AssistantTurnRequest request = new AssistantTurnRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, AssistantInteractionMode.AGENT, commandId
        );
        AtomicBoolean cancelled = new AtomicBoolean(false);
        when(authorization.captureLease(any(), any()))
                .thenReturn(Mono.just(mock(com.svedentsov.qa.iam.security.BackgroundAuthorizationLease.class)));
        when(repository.isSessionOwnedBy(sessionId, "qa")).thenReturn(Mono.just(true));
        when(repository.createOrLoad(eq(commandId), eq(commandId), eq(sessionId), eq("owner-1"), any()))
                .thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));
        when(repository.isCancelled(commandId)).thenAnswer(ignored -> Mono.delay(Duration.ofSeconds(2))
                .map(tick -> cancelled.get()));
        when(repository.isTerminal(commandId)).thenReturn(Mono.just(true));
        when(assistantTurnPort.stream(request)).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                Flux.<AssistantStreamEvent>never()
        ));
        AssistantEventStreamService service = new AssistantEventStreamService(
                assistantTurnPort,
                repository,
                mock(TurnJournalQueryService.class),
                supervisor,
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(),
                authorization,
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                mock(TaskLifecycleService.class)
        );

        StepVerifier.create(service.start(request, identity("owner-1")))
                .expectNext(cursor)
                .verifyComplete();
        ArgumentCaptor<Mono> execution = ArgumentCaptor.forClass(Mono.class);
        verify(supervisor).launch(any(), execution.capture(), any());

        StepVerifier.withVirtualTime(() -> (Mono<Void>) execution.getValue())
                .expectSubscription()
                .expectNoEvent(Duration.ofMillis(1_800))
                .then(() -> cancelled.set(true))
                .thenAwait(Duration.ofMillis(300))
                .verifyComplete();
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void successfulTerminalDoesNotCancelTheDetachedExecutionPublisher() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        AssistantTurnPort assistantTurnPort = mock(AssistantTurnPort.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(commandId, commandId, -1, false);
        AssistantTurnRequest request = new AssistantTurnRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, AssistantInteractionMode.AGENT, commandId
        );
        AtomicBoolean sourceCancelled = new AtomicBoolean(false);
        when(authorization.captureLease(any(), any()))
                .thenReturn(Mono.just(mock(com.svedentsov.qa.iam.security.BackgroundAuthorizationLease.class)));
        when(repository.isSessionOwnedBy(sessionId, "qa")).thenReturn(Mono.just(true));
        when(repository.createOrLoad(eq(commandId), eq(commandId), eq(sessionId), eq("owner-1"), any()))
                .thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));
        when(repository.isCancelled(commandId)).thenReturn(Mono.just(false));
        when(repository.isTerminal(commandId)).thenReturn(Mono.just(true));
        when(assistantTurnPort.stream(request)).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                Flux.<AssistantStreamEvent>empty()
                        .delaySubscription(Duration.ofMillis(300))
                        .doOnCancel(() -> sourceCancelled.set(true))
        ));
        AssistantEventStreamService service = new AssistantEventStreamService(
                assistantTurnPort,
                repository,
                mock(TurnJournalQueryService.class),
                supervisor,
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(),
                authorization,
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                mock(TaskLifecycleService.class)
        );

        StepVerifier.create(service.start(request, identity("owner-1")))
                .expectNext(cursor)
                .verifyComplete();
        ArgumentCaptor<Mono> execution = ArgumentCaptor.forClass(Mono.class);
        verify(supervisor).launch(any(), execution.capture(), any());

        StepVerifier.create((Mono<Void>) execution.getValue())
                .expectComplete()
                .verify(Duration.ofSeconds(2));

        assertThat(sourceCancelled).isFalse();
    }

    private AssistantEventStreamService service(AssistantEventJournalRepository repository) {
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AsyncTask activeTask = AsyncTask.builder()
                .id(UUID.randomUUID())
                .status(TaskStatus.RUNNING)
                .build();
        when(taskLifecycleService.getActiveTaskForSession(any())).thenReturn(Mono.just(activeTask));
        when(taskLifecycleService.cancel(activeTask.getId())).thenReturn(Mono.empty());
        return service(repository, taskLifecycleService);
    }

    private AssistantEventStreamService service(
            AssistantEventJournalRepository repository,
            TaskLifecycleService taskLifecycleService
    ) {
        return new AssistantEventStreamService(
                mock(AssistantTurnPort.class),
                repository,
                mock(TurnJournalQueryService.class),
                mock(OrchestrationBackgroundProcessSupervisor.class),
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(),
                mock(BackgroundAuthorizationService.class),
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                taskLifecycleService
        );
    }

    private RequestIdentity identity(String userId) {
        return RequestIdentity.authenticated("qa", userId, List.of(), List.of(), List.of(), List.of());
    }
}
