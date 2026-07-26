package com.svedentsov.qa.agent.events.api;

import com.svedentsov.qa.agent.events.EventProcessingService;
import com.svedentsov.qa.agent.events.security.WebhookEnvelopeSecurityService;
import com.svedentsov.qa.agent.events.security.WebhookSecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    @Mock
    private WebhookSecurityService securityService;

    @Mock
    private EventProcessingService eventProcessingService;

    private WebhookController controller;
    private WebhookEnvelopeSecurityService envelopeSecurityService;

    @BeforeEach
    void setUp() {
        envelopeSecurityService = new WebhookEnvelopeSecurityService();
        controller = new WebhookController(
                securityService,
                envelopeSecurityService,
                eventProcessingService
        );
    }

    @Test
    void rejectsGithubDefaultSecretModeFromRemoteAddressBeforeProcessing() {
        when(securityService.usesDefaultWebhookSecret()).thenReturn(true);
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/github")
                .remoteAddress(new InetSocketAddress("203.0.113.10", 443))
                .localAddress(new InetSocketAddress("127.0.0.1", 8080))
                .build();

        assertThatThrownBy(() -> controller.handleGitHubWebhook(
                "sha256=signature",
                "push",
                request,
                Mono.just("{}")
        ))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getReason()).isEqualTo("Небезопасный режим вебхука разрешен только для локального адреса: github");
                });
        verifyNoInteractions(eventProcessingService);
    }

    @Test
    void allowsGithubDefaultSecretModeFromLoopbackWhenSignatureIsValid() {
        when(securityService.usesDefaultWebhookSecret()).thenReturn(true);
        when(securityService.isValidGitHubSignature("{}", "sha256=signature")).thenReturn(true);
        when(eventProcessingService.processGitHubEvent("push", "{}"))
                .thenReturn(Mono.empty());
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/github")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 8080))
                .build();

        ResponseEntity<Void> response = controller.handleGitHubWebhook(
                        "sha256=signature",
                        "push",
                        request,
                        Mono.just("{}")
                )
                .block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(eventProcessingService).processGitHubEvent("push", "{}");
    }

    @Test
    void propagatesGithubProcessingFailureAndAllowsProviderRetry() {
        IllegalStateException failure = new IllegalStateException("pipeline failed");
        when(securityService.usesDefaultWebhookSecret()).thenReturn(true);
        when(securityService.isValidGitHubSignature("{}", "sha256=signature")).thenReturn(true);
        when(eventProcessingService.processGitHubEvent("push", "{}"))
                .thenReturn(Mono.error(failure), Mono.empty());
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/github")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 8080))
                .build();

        StepVerifier.create(controller.handleGitHubWebhook(
                        "sha256=signature",
                        "push",
                        request,
                        Mono.just("{}")
                ))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
                .verify();

        StepVerifier.create(controller.handleGitHubWebhook(
                        "sha256=signature",
                        "push",
                        request,
                        Mono.just("{}")
                ))
                .assertNext(response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
                .verifyComplete();

        verify(eventProcessingService, times(2)).processGitHubEvent("push", "{}");
    }

    @Test
    void rejectsJiraDefaultSecretModeFromRemoteAddressBeforeProcessing() {
        when(securityService.usesDefaultJiraSecret()).thenReturn(true);
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .remoteAddress(new InetSocketAddress("203.0.113.10", 443))
                .localAddress(new InetSocketAddress("127.0.0.1", 8080))
                .build();

        assertThatThrownBy(() -> controller.handleJiraWebhook(
                "sha256=" + "a".repeat(64),
                "1784970000",
                "delivery-1",
                request,
                Mono.just("{}")
        ))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getReason()).isEqualTo("Небезопасный режим вебхука разрешен только для локального адреса: jira");
                });
        verifyNoInteractions(eventProcessingService);
    }

    @Test
    void acceptsSignedJiraDeliveryAndRejectsItsReplay() {
        String signature = "sha256=" + "a".repeat(64);
        when(securityService.usesDefaultJiraSecret()).thenReturn(false);
        when(securityService.isValidJiraSignature("{}", signature, "1784970000", "delivery-1"))
                .thenReturn(true);
        when(eventProcessingService.processJiraEvent("{}")).thenReturn(Mono.empty());
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .remoteAddress(new InetSocketAddress("203.0.113.10", 443))
                .build();

        ResponseEntity<Void> first = controller.handleJiraWebhook(
                signature,
                "1784970000",
                "delivery-1",
                request,
                Mono.just("{}")
        ).block();
        ResponseEntity<Void> replay = controller.handleJiraWebhook(
                signature,
                "1784970000",
                "delivery-1",
                request,
                Mono.just("{}")
        ).block();

        assertThat(first).isNotNull();
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(replay).isNotNull();
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        verify(eventProcessingService).processJiraEvent("{}");
    }
}
