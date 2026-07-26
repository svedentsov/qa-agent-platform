package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.journal.TurnJournalIdentity;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssistantEventStreamResumeTest {

    @Test
    void retainedCommandTombstoneMapsMissingTransportCursorToGone() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        TurnJournalQueryService journal = mock(TurnJournalQueryService.class);
        UUID eventId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID canonicalJournalId = TurnJournalIdentity.canonicalIdForClientTurn(commandId);
        when(repository.cursor(eventId, "qa-owner", sessionId)).thenReturn(Mono.empty());
        when(journal.replay(canonicalJournalId, "qa-owner", -1, 1)).thenReturn(Mono.just(replay(
                TurnJournalQueryService.ReplayState.GONE,
                canonicalJournalId,
                sessionId
        )));

        StepVerifier.create(service(repository, journal).resume(
                        eventId, sessionId, commandId, identity()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GONE);
                    assertThat(response.getReason()).isEqualTo("CURSOR_EXPIRED");
                })
                .verify();
    }

    @Test
    void activeCommandWithMissingTransportCursorFailsIntegrityClosed() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        TurnJournalQueryService journal = mock(TurnJournalQueryService.class);
        UUID eventId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID canonicalJournalId = TurnJournalIdentity.canonicalIdForClientTurn(commandId);
        when(repository.cursor(eventId, "qa-owner", sessionId)).thenReturn(Mono.empty());
        when(journal.replay(canonicalJournalId, "qa-owner", -1, 1)).thenReturn(Mono.just(replay(
                TurnJournalQueryService.ReplayState.ACTIVE,
                canonicalJournalId,
                sessionId
        )));

        StepVerifier.create(service(repository, journal).resume(
                        eventId, sessionId, commandId, identity()
                ))
                .expectErrorSatisfies(error -> assertThat(((ResponseStatusException) error)
                        .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND))
                .verify();
    }

    @Test
    void existingOwnedCursorDoesNotConsultTombstones() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        TurnJournalQueryService journal = mock(TurnJournalQueryService.class);
        UUID eventId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(
                commandId, commandId, 4, false
        );
        when(repository.cursor(eventId, "qa-owner", sessionId)).thenReturn(Mono.just(cursor));

        StepVerifier.create(service(repository, journal).resume(
                        eventId, sessionId, commandId, identity()
                ))
                .expectNext(cursor)
                .verifyComplete();

        verifyNoInteractions(journal);
    }

    private TurnJournalQueryService.Replay replay(
            TurnJournalQueryService.ReplayState state,
            UUID commandId,
            UUID sessionId
    ) {
        return new TurnJournalQueryService.Replay(
                state,
                commandId,
                commandId,
                sessionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                null,
                4,
                TurnOutcome.SUCCEEDED,
                List.of()
        );
    }

    private AssistantEventStreamService service(
            AssistantEventJournalRepository repository,
            TurnJournalQueryService journal
    ) {
        return new AssistantEventStreamService(
                mock(AssistantTurnPort.class),
                repository,
                journal,
                mock(OrchestrationBackgroundProcessSupervisor.class),
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(),
                mock(BackgroundAuthorizationService.class),
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                mock(com.svedentsov.qa.shared.task.TaskLifecycleService.class)
        );
    }

    private RequestIdentity identity() {
        return new RequestIdentity("qa", "qa-owner", List.of(), List.of());
    }
}
