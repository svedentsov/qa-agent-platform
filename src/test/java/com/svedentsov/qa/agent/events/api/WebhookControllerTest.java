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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    @Mock
    private WebhookSecurityService securityService;

    @Mock
    private EventProcessingService eventProcessingService;

    private WebhookController controller;

    @BeforeEach
    void setUp() {
        controller = new WebhookController(
                securityService,
                new WebhookEnvelopeSecurityService(),
                eventProcessingService
        );
        ReflectionTestUtils.setField(controller, "jiraSecretToken", "secure-jira-token");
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
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(eventProcessingService).processGitHubEvent("push", "{}");
    }

    @Test
    void rejectsJiraDefaultSecretModeFromRemoteAddressBeforeProcessing() {
        ReflectionTestUtils.setField(controller, "jiraSecretToken", "your_jira_secret_token");
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .remoteAddress(new InetSocketAddress("203.0.113.10", 443))
                .localAddress(new InetSocketAddress("127.0.0.1", 8080))
                .build();

        assertThatThrownBy(() -> controller.handleJiraWebhook(
                "your_jira_secret_token",
                request,
                Mono.just("{}")
        ))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getReason()).isEqualTo("Небезопасный режим вебхука разрешен только для локального адреса: jira");
                });
        verifyNoInteractions(eventProcessingService);
    }
}
