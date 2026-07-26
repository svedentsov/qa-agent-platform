package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.adapter.JdkFlowAdapter;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantEventStreamIdempotencyTest {

    private AssistantTurnPort assistantTurnPort;
    private AssistantEventJournalRepository repository;
    private OrchestrationBackgroundProcessSupervisor supervisor;
    private BackgroundAuthorizationService backgroundAuthorizationService;
    private AuthorizationDeniedCanonicalAuditProducer authorizationDeniedAudit;
    private AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry;
    private AssistantEventStreamService service;
    private UUID proposedStreamId;

    @BeforeEach
    void setUp() {
        assistantTurnPort = mock(AssistantTurnPort.class);
        repository = mock(AssistantEventJournalRepository.class);
        supervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        backgroundAuthorizationService = mock(BackgroundAuthorizationService.class);
        when(backgroundAuthorizationService.captureLease(any(), any()))
                .thenReturn(Mono.just(mock(BackgroundAuthorizationLease.class)));
        authorizationDeniedAudit = mock(AuthorizationDeniedCanonicalAuditProducer.class);
        when(authorizationDeniedAudit.authorizationDenied(any(), any(), anyString()))
                .thenReturn(Mono.empty());
        proposedStreamId = UUID.randomUUID();
        authorizationLeaseRegistry = new AssistantTurnAuthorizationLeaseRegistry();
        when(assistantTurnPort.stream(any(AssistantTurnRequest.class)))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Flux.empty()));
        when(repository.isTerminal(any())).thenReturn(Mono.just(false));
        when(repository.isCancelled(any())).thenReturn(Mono.just(false));
        when(repository.isSessionOwnedBy(any(), anyString())).thenReturn(Mono.just(true));
        service = new AssistantEventStreamService(
                assistantTurnPort,
                repository,
                mock(TurnJournalQueryService.class),
                supervisor,
                new ObjectMapper().findAndRegisterModules(),
                namespace -> proposedStreamId,
                OrchestrationTelemetry.noop(),
                backgroundAuthorizationService,
                authorizationDeniedAudit,
                authorizationLeaseRegistry,
                mock(com.svedentsov.qa.shared.task.TaskLifecycleService.class)
        );
    }

    @Test
    void firstSubmissionUsesClientTurnAsCommandAndLaunchesRuntimeOnce() {
        UUID clientTurnId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantTurnRequest request = request(sessionId, clientTurnId, "first submission");
        AssistantStreamCursor cursor = new AssistantStreamCursor(
                clientTurnId, clientTurnId, -1, false
        );
        when(repository.createOrLoad(
                eq(clientTurnId), eq(clientTurnId), eq(sessionId), eq("qa-owner"), anyString()
        )).thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));

        StepVerifier.create(service.start(request, identity()))
                .expectNext(cursor)
                .verifyComplete();

        verify(supervisor).launch(
                eq("assistant-event-stream-" + clientTurnId), any(Mono.class), any()
        );
    }

    @Test
    void exactRetryLoadsExistingCursorWithoutLaunchingRuntimeAgain() {
        UUID clientTurnId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID existingStreamId = UUID.randomUUID();
        AssistantTurnRequest request = request(sessionId, clientTurnId, "same submission");
        AssistantStreamCursor existing = new AssistantStreamCursor(
                existingStreamId, clientTurnId, -1, false
        );
        when(repository.createOrLoad(
                eq(clientTurnId), eq(clientTurnId), eq(sessionId), eq("qa-owner"), anyString()
        )).thenReturn(Mono.just(new AssistantStreamRegistration(existing, false)));

        StepVerifier.create(service.start(request, identity()))
                .expectNext(existing)
                .verifyComplete();

        verify(assistantTurnPort, never()).stream(any());
        verify(supervisor, never()).launch(anyString(), any(Mono.class), any());
    }

    @Test
    void conflictingReuseOfClientTurnIdFailsClosed() {
        UUID clientTurnId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantTurnRequest request = request(sessionId, clientTurnId, "conflicting submission");
        when(repository.createOrLoad(
                eq(clientTurnId), eq(clientTurnId), eq(sessionId), eq("qa-owner"), anyString()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.start(request, identity()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode().value()).isEqualTo(409);
                })
                .verify();

        verify(assistantTurnPort, never()).stream(any());
        verify(supervisor, never()).launch(anyString(), any(Mono.class), any());
    }

    @Test
    void missingClientTurnIdIsRejectedInsteadOfCreatingANewIdentity() {
        UUID sessionId = UUID.randomUUID();
        AssistantTurnRequest request = null;

        StepVerifier.create(service.start(request, identity()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode().value()).isEqualTo(400);
                })
                .verify();

        verify(repository, never()).createOrLoad(any(), any(), any(), anyString(), anyString());
        verify(assistantTurnPort, never()).stream(any());
    }

    @Test
    void missingAndForeignSessionsShareOneFailClosedAdmissionOutcome() {
        UUID clientTurnId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantTurnRequest request = request(sessionId, clientTurnId, "forged session");
        when(repository.isSessionOwnedBy(sessionId, "qa")).thenReturn(Mono.just(false));

        StepVerifier.create(service.start(request, identity()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(com.svedentsov.qa.shared.exception.AccessDeniedException.class);
                    assertThat(error.getMessage()).isEqualTo("Assistant session is unavailable.");
                })
                .verify();

        verify(repository, never()).createOrLoad(any(), any(), any(), anyString(), anyString());
        verify(backgroundAuthorizationService, never()).captureLease(any(), any());
        verify(authorizationDeniedAudit).authorizationDenied(
                org.mockito.ArgumentMatchers.eq(clientTurnId),
                any(),
                org.mockito.ArgumentMatchers.eq(IamPermissionCatalog.ORCHESTRATION_EXECUTE)
        );
        verify(supervisor, never()).launch(anyString(), any(Mono.class), any());
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void durableTurnMakesTheCapturedLeaseAvailableOnlyWhileItsFlowRuns() {
        UUID clientTurnId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantTurnRequest request = request(sessionId, clientTurnId, "authorized turn");
        AssistantStreamCursor cursor = new AssistantStreamCursor(clientTurnId, clientTurnId, -1, false);
        BackgroundAuthorizationLease lease = mock(BackgroundAuthorizationLease.class);
        AtomicReference<BackgroundAuthorizationLease> observedLease = new AtomicReference<>();
        when(backgroundAuthorizationService.captureLease(
                eq(IamPermissionCatalog.PLATFORM_USE),
                argThat(scope -> scope != null
                        && scope.identifier().equals("assistant-turn:" + sessionId))
        )).thenReturn(Mono.just(lease));
        when(repository.createOrLoad(
                eq(clientTurnId), eq(clientTurnId), eq(sessionId), eq("qa-owner"), anyString()
        )).thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));
        when(assistantTurnPort.stream(request)).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                Flux.defer(() -> authorizationLeaseRegistry.find(clientTurnId)
                        .doOnNext(observedLease::set)
                        .thenMany(Flux.just(new com.svedentsov.qa.assistant.contract.AssistantStreamEvent.Done("done"))))
        ));
        when(repository.hasEventType(clientTurnId, "completed")).thenReturn(Mono.just(false));
        when(repository.append(
                any(AssistantStreamCursor.class), any(), anyString(), anyString(),
                any(com.svedentsov.qa.assistant.contract.AssistantEventPayload.class),
                any(Boolean.class), any(com.svedentsov.qa.assistant.contract.AssistantTurnOutcome.class)
        )).thenReturn(Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(), clientTurnId, 0, "completed", "{}", true
        )));

        StepVerifier.create(service.start(request, identity()))
                .expectNext(cursor)
                .verifyComplete();

        ArgumentCaptor<Mono> execution = ArgumentCaptor.forClass(Mono.class);
        verify(supervisor).launch(eq("assistant-event-stream-" + clientTurnId), execution.capture(), any());
        StepVerifier.create((Mono<Void>) execution.getValue()).verifyComplete();

        assertThat(observedLease.get()).isSameAs(lease);
        StepVerifier.create(authorizationLeaseRegistry.find(clientTurnId))
                .verifyComplete();
    }

    private AssistantTurnRequest request(UUID sessionId, UUID clientTurnId, String query) {
        return new AssistantTurnRequest(
                query, sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, AssistantInteractionMode.AGENT, clientTurnId
        );
    }

    private RequestIdentity identity() {
        return new RequestIdentity("qa", "qa-owner", List.of(), List.of());
    }
}
