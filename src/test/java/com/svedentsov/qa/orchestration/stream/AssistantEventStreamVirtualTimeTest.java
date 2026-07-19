package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssistantEventStreamVirtualTimeTest {

    @Test
    void pollingReplayUsesVirtualTimeAndStopsAtTerminalEnvelope() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID streamId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(streamId, UUID.randomUUID(), -1, false);
        AssistantJournalEvent terminal = new AssistantJournalEvent(
                UUID.randomUUID(), streamId, 0, "completed", "{}", true
        );
        when(repository.after(streamId, -1)).thenReturn(Flux.empty(), Flux.just(terminal));

        StepVerifier.withVirtualTime(() -> service(repository).events(cursor))
                .thenAwait(Duration.ofMillis(150))
                .expectNext(terminal)
                .verifyComplete();
    }

    @Test
    void pollingReplayDoesNotOverflowWhenSubscriberPausesDemand() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID streamId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(streamId, UUID.randomUUID(), -1, false);
        AssistantJournalEvent first = new AssistantJournalEvent(
                UUID.randomUUID(), streamId, 0, "content", "{}", false
        );
        AssistantJournalEvent terminal = new AssistantJournalEvent(
                UUID.randomUUID(), streamId, 1, "completed", "{}", true
        );
        when(repository.after(streamId, -1)).thenReturn(Flux.just(first));
        when(repository.after(streamId, 0)).thenReturn(Flux.just(terminal));

        StepVerifier.withVirtualTime(() -> service(repository).events(cursor), 1)
                .expectNext(first)
                // Demand is now zero. A timer-driven poller eventually overflows here even
                // though the terminal envelope is already waiting in the next finite poll.
                .thenAwait(Duration.ofSeconds(60))
                .thenRequest(1)
                .expectNext(terminal)
                .verifyComplete();
    }

    private AssistantEventStreamService service(AssistantEventJournalRepository repository) {
        return new AssistantEventStreamService(
                mock(AssistantTurnPort.class), repository,
                mock(TurnJournalQueryService.class),
                new OrchestrationBackgroundProcessSupervisor(), new ObjectMapper(), namespace -> UUID.randomUUID(),
                OrchestrationTelemetry.noop(), mock(BackgroundAuthorizationService.class),
                new AssistantTurnAuthorizationLeaseRegistry()
        );
    }
}
