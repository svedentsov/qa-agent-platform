package com.svedentsov.qa.orchestration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnPort;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.stream.AssistantEventStreamService;
import com.svedentsov.qa.orchestration.stream.AssistantJournalEvent;
import com.svedentsov.qa.orchestration.stream.AssistantStreamCursor;
import com.svedentsov.qa.orchestration.stream.AssistantStreamFaultInjector;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.UUID;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class UniversalControllerTest {

    @Mock
    private AssistantTurnPort assistantTurnPort;
    @Mock
    private AssistantEventStreamService assistantEventStreamService;
    @Mock
    private SecurityContextAccessor securityContextAccessor;
    @Mock
    private ProjectAccessPolicy projectAccessPolicy;

    @ParameterizedTest
    @ValueSource(strings = {
            "E2E020_INVALID_SSE_EVENT",
            "E2E092_ASK_STREAM_HTTP_500",
            "E2E093_ASK_STREAM_INVALID_CONTENT_TYPE",
            "E2E094_STREAM_ABORT_AFTER_CONTENT"
    })
    void queryTextCannotActivateTransportFaults(String marker) {
        UniversalController controller = controller();
        UniversalRequest request = request(marker);
        AssistantTurnRequest turn = UniversalAssistantContractMapper.toAssistantTurnRequest(request);
        when(assistantTurnPort.stream(turn)).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                Flux.just(new AssistantStreamEvent.Content("regular runtime response"))));

        ResponseEntity<?> response = controller.askStream(request, "legacy", null).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_EVENT_STREAM);
        @SuppressWarnings("unchecked")
        Flux<ServerSentEvent<String>> body = (Flux<ServerSentEvent<String>>) response.getBody();
        StepVerifier.create(body)
                .assertNext(event -> assertThat(event.data())
                        .contains("\"type\":\"content\"")
                        .contains("regular runtime response"))
                .verifyComplete();
        verify(assistantTurnPort).stream(turn);
    }

    @org.junit.jupiter.api.Test
    void versionedStreamPublishesDurableSseIdentityAndEnvelope() {
        UniversalController controller = controller();
        UniversalRequest request = request("release gate");
        RequestIdentity identity = RequestIdentity.serverFixed(
                "qa", "qa-1", java.util.List.of(), java.util.List.of("ORCHESTRATION_EXECUTE"),
                java.util.List.of(), java.util.List.of()
        );
        UUID streamId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AssistantStreamCursor cursor = new AssistantStreamCursor(streamId, commandId, -1, false);
        AssistantTurnRequest assistantRequest = UniversalAssistantContractMapper.toAssistantTurnRequest(request);
        String envelope = "{\"schemaVersion\":1,\"eventType\":\"completed\"}";
        when(securityContextAccessor.getCurrentTrustedIdentity()).thenReturn(reactor.core.publisher.Mono.just(identity));
        when(assistantEventStreamService.start(assistantRequest, identity))
                .thenReturn(reactor.core.publisher.Mono.just(cursor));
        when(assistantEventStreamService.events(cursor)).thenReturn(Flux.just(
                new AssistantJournalEvent(eventId, streamId, 0, "completed", envelope, true)
        ));

        ResponseEntity<?> response = controller.askStreamV2(request, null).block();

        @SuppressWarnings("unchecked")
        Flux<ServerSentEvent<String>> body = (Flux<ServerSentEvent<String>>) response.getBody();
        StepVerifier.create(body)
                .assertNext(event -> {
                    assertThat(event.id()).isEqualTo(eventId.toString());
                    assertThat(event.event()).isEqualTo("assistant.v1.completed");
                    assertThat(event.data()).isEqualTo(envelope);
                })
                .verifyComplete();
        verify(assistantEventStreamService, never()).resume(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @org.junit.jupiter.api.Test
    void httpStreamUsesDurableProtocolWhenVersionHeaderIsAbsent() {
        UniversalController controller = controller();
        UniversalRequest request = request("durable by default");
        RequestIdentity identity = RequestIdentity.serverFixed(
                "qa", "qa-1", java.util.List.of(), java.util.List.of("ORCHESTRATION_EXECUTE"),
                java.util.List.of(), java.util.List.of()
        );
        AssistantStreamCursor cursor = new AssistantStreamCursor(
                UUID.randomUUID(), UUID.randomUUID(), -1, false
        );
        AssistantTurnRequest assistantRequest = UniversalAssistantContractMapper.toAssistantTurnRequest(request);
        when(securityContextAccessor.getCurrentTrustedIdentity())
                .thenReturn(reactor.core.publisher.Mono.just(identity));
        when(assistantEventStreamService.start(assistantRequest, identity))
                .thenReturn(reactor.core.publisher.Mono.just(cursor));
        when(assistantEventStreamService.events(cursor)).thenReturn(Flux.empty());

        ResponseEntity<?> response = controller.askStream(request, null, null).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(assistantEventStreamService).start(assistantRequest, identity);
        verify(assistantTurnPort, never()).stream(assistantRequest);
    }

    @org.junit.jupiter.api.Test
    void httpStreamRejectsUnknownProtocolInsteadOfSilentlyFallingBack() {
        UniversalController controller = controller();
        UniversalRequest request = request("unknown protocol");

        StepVerifier.create(controller.askStream(request, "2", null))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
                    assertThat(((org.springframework.web.server.ResponseStatusException) error).getStatusCode())
                            .isEqualTo(HttpStatus.BAD_REQUEST);
                })
                .verify();

        verify(assistantTurnPort, never()).stream(org.mockito.ArgumentMatchers.any());
        verify(assistantEventStreamService, never()).start(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private UniversalController controller() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.addMixIn(AssistantStreamEvent.class, TestAssistantStreamEventMixin.class);
        return new UniversalController(
                assistantTurnPort,
                objectMapper,
                assistantEventStreamService,
                securityContextAccessor,
                new AssistantStreamFaultInjector(false, Duration.ofSeconds(1)),
                projectAccessPolicy
        );
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes(@JsonSubTypes.Type(
            value = AssistantStreamEvent.Content.class,
            name = "content"))
    private abstract static class TestAssistantStreamEventMixin {
    }

    private UniversalRequest request(String query) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
