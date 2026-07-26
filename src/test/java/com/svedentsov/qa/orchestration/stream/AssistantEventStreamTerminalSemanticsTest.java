package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantEventStreamTerminalSemanticsTest {

    @Test
    void ordinaryDoneIsCanonicalSuccess() {
        Scenario scenario = scenario(Flux.just(new AssistantStreamEvent.Done("saved")));

        scenario.execute();

        assertThat(scenario.appends()).singleElement().satisfies(call -> {
            assertThat(call.payload()).isEqualTo(new AssistantEventPayload.Completed(
                    "saved", AssistantTurnOutcome.SUCCEEDED
            ));
            assertThat(call.terminal()).isTrue();
            assertThat(call.outcome()).isEqualTo(AssistantTurnOutcome.SUCCEEDED);
        });
    }

    @Test
    void errorSignalDoesNotEraseFollowingTypedTimeoutOutcome() {
        Scenario scenario = scenario(Flux.just(
                new AssistantStreamEvent.Error(
                        "provider timed out",
                        AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                        true,
                        "diag-timeout"
                ),
                new AssistantStreamEvent.Done("timed out", AssistantRuntimeStatus.TIMEOUT)
        ));

        scenario.execute();

        assertThat(scenario.appends()).hasSize(2);
        AppendCall progress = scenario.appends().getFirst();
        assertThat(progress.payload()).isEqualTo(new AssistantEventPayload.Progress(
                "error", "provider timed out"
        ));
        assertThat(progress.terminal()).isFalse();
        AppendCall terminal = scenario.appends().getLast();
        assertThat(terminal.payload()).isEqualTo(new AssistantEventPayload.Completed(
                "timed out", AssistantTurnOutcome.TIMED_OUT
        ));
        assertThat(terminal.terminal()).isTrue();
        assertThat(terminal.outcome()).isEqualTo(AssistantTurnOutcome.TIMED_OUT);
    }

    @Test
    void pendingApprovalIsAResumableBoundaryNotATerminalOutcome() {
        Scenario scenario = scenario(Flux.just(
                new AssistantStreamEvent.Done("approval required", AssistantRuntimeStatus.PENDING_APPROVAL)
        ));

        scenario.execute();

        assertThat(scenario.appends()).singleElement().satisfies(call -> {
            assertThat(call.outcome()).isEqualTo(AssistantTurnOutcome.PENDING_APPROVAL);
            assertThat(call.terminal()).isFalse();
        });
    }

    @Test
    void loneErrorIsTerminalizedAfterTheProducerCompletes() {
        Scenario scenario = scenario(Flux.just(new AssistantStreamEvent.Error(
                "failed safely",
                AssistantErrorCode.INTERNAL_FAILURE,
                false,
                "diag-failed"
        )));

        scenario.execute();

        assertThat(scenario.appends()).hasSize(2);
        assertThat(scenario.appends().getFirst().payload())
                .isInstanceOf(AssistantEventPayload.Progress.class);
        AppendCall terminal = scenario.appends().getLast();
        assertThat(terminal.payload()).isInstanceOf(AssistantEventPayload.Failed.class);
        assertThat(terminal.terminal()).isTrue();
        assertThat(terminal.outcome()).isEqualTo(AssistantTurnOutcome.FAILED);
    }

    @Test
    void authorizationFailureRacingAnAlreadyCommittedTerminalIsBenign() {
        Scenario scenario = scenario(Flux.error(new StaleBackgroundAuthorizationException()));
        when(scenario.repository().isTerminal(scenario.cursor().streamId()))
                .thenReturn(Mono.just(false), Mono.just(true));
        when(scenario.repository().append(
                any(AssistantStreamCursor.class), any(), anyString(), anyString(),
                any(AssistantEventPayload.class), any(Boolean.class), any(AssistantTurnOutcome.class), any()
        )).thenReturn(Mono.error(new AssistantStreamNotWritableException()));

        scenario.execute();

        assertThat(scenario.appends()).isEmpty();
    }

    private Scenario scenario(Flux<AssistantStreamEvent> responses) {
        AssistantTurnPort assistantTurnPort = mock(AssistantTurnPort.class);
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(OrchestrationBackgroundProcessSupervisor.class);
        BackgroundAuthorizationService backgroundAuthorizationService = mock(BackgroundAuthorizationService.class);
        when(backgroundAuthorizationService.captureLease(any(), any()))
                .thenReturn(Mono.just(mock(BackgroundAuthorizationLease.class)));
        UUID commandId = UUID.randomUUID();
        UUID streamId = commandId;
        UUID sessionId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(streamId, commandId, -1, false);
        AssistantTurnRequest request = new AssistantTurnRequest(
                "question", sessionId, null, null, null, null, null,
                List.of(), List.of(), null, null, null, AssistantInteractionMode.AGENT, commandId
        );
        List<AppendCall> appends = new ArrayList<>();

        when(assistantTurnPort.stream(request))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(responses));
        when(repository.hasEventType(streamId, "completed")).thenReturn(Mono.just(false));
        when(repository.isTerminal(streamId)).thenReturn(Mono.just(false));
        when(repository.isCancelled(streamId)).thenReturn(Mono.just(false));
        when(repository.isSessionOwnedBy(sessionId, "qa")).thenReturn(Mono.just(true));
        when(repository.createOrLoad(
                org.mockito.ArgumentMatchers.eq(streamId),
                org.mockito.ArgumentMatchers.eq(commandId),
                org.mockito.ArgumentMatchers.eq(sessionId),
                org.mockito.ArgumentMatchers.eq("qa-owner"),
                anyString()
        ))
                .thenReturn(Mono.just(new AssistantStreamRegistration(cursor, true)));
        when(repository.append(
                any(AssistantStreamCursor.class), any(), anyString(), anyString(),
                any(AssistantEventPayload.class), any(Boolean.class), any(AssistantTurnOutcome.class)
        )).thenAnswer(invocation -> {
            AssistantEventPayload payload = invocation.getArgument(4);
            boolean terminal = invocation.getArgument(5);
            AssistantTurnOutcome outcome = invocation.getArgument(6);
            String eventType = invocation.getArgument(3);
            appends.add(new AppendCall(payload, terminal, outcome));
            return Mono.just(new AssistantJournalEvent(
                    UUID.randomUUID(), streamId, appends.size() - 1L, eventType, "{}", terminal
            ));
        });
        when(repository.append(
                any(AssistantStreamCursor.class), any(), anyString(), anyString(),
                any(AssistantEventPayload.class), any(Boolean.class), any(AssistantTurnOutcome.class), any()
        )).thenAnswer(invocation -> {
            AssistantEventPayload payload = invocation.getArgument(4);
            boolean terminal = invocation.getArgument(5);
            AssistantTurnOutcome outcome = invocation.getArgument(6);
            String eventType = invocation.getArgument(3);
            appends.add(new AppendCall(payload, terminal, outcome));
            return Mono.just(new AssistantJournalEvent(
                    UUID.randomUUID(), streamId, appends.size() - 1L, eventType, "{}", terminal
            ));
        });
        AssistantEventStreamService service = new AssistantEventStreamService(
                assistantTurnPort,
                repository,
                mock(TurnJournalQueryService.class),
                supervisor,
                new ObjectMapper().findAndRegisterModules(),
                namespace -> streamId,
                OrchestrationTelemetry.noop(),
                backgroundAuthorizationService,
                com.svedentsov.qa.iam.security.AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests(),
                new AssistantTurnAuthorizationLeaseRegistry(),
                mock(com.svedentsov.qa.shared.task.TaskLifecycleService.class)
        );
        return new Scenario(service, supervisor, repository, request, cursor, appends);
    }

    private record Scenario(
            AssistantEventStreamService service,
            OrchestrationBackgroundProcessSupervisor supervisor,
            AssistantEventJournalRepository repository,
            AssistantTurnRequest request,
            AssistantStreamCursor cursor,
            List<AppendCall> appends
    ) {
        @SuppressWarnings({"rawtypes", "unchecked"})
        void execute() {
            StepVerifier.create(service.start(
                            request,
                            new RequestIdentity("qa", "qa-owner", List.of(), List.of())
                    ))
                    .expectNext(cursor)
                    .verifyComplete();
            ArgumentCaptor<Mono> execution = ArgumentCaptor.forClass(Mono.class);
            verify(supervisor).launch(anyString(), execution.capture(), any());
            StepVerifier.create((Mono<Void>) execution.getValue()).verifyComplete();
        }
    }

    private record AppendCall(
            AssistantEventPayload payload,
            boolean terminal,
            AssistantTurnOutcome outcome
    ) {
    }
}
