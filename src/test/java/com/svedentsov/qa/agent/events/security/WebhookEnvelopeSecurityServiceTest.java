package com.svedentsov.qa.agent.events.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookEnvelopeSecurityServiceTest {

    private final WebhookEnvelopeSecurityService service = new WebhookEnvelopeSecurityService();

    @Test
    void rejectsWebhookBodyOverOneMegabyte() {
        String payload = "a".repeat(1_048_577);

        assertThatThrownBy(() -> service.requireBodyWithinLimit(payload))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
                    assertThat(error.getReason()).isEqualTo("Тело вебхука превышает допустимый размер.");
                });
    }

    @Test
    void marksOnlyFirstDeliveryAsNew() {
        boolean first = service.markFirstDelivery("github", "push", "signature", "{\"ok\":true}");
        boolean duplicate = service.markFirstDelivery("github", "push", "signature", "{\"ok\":true}");
        boolean anotherPayload = service.markFirstDelivery("github", "push", "signature", "{\"ok\":false}");

        assertThat(first).isTrue();
        assertThat(duplicate).isFalse();
        assertThat(anotherPayload).isTrue();
    }

    @Test
    void requiresAuthHeadersBeforeBodyRead() {
        assertThatThrownBy(() -> service.requireHeader("", "X-Hub-Signature-256"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(error.getReason()).isEqualTo("Отсутствует обязательный заголовок вебхука: X-Hub-Signature-256");
                });
    }

    @Test
    void rejectsDeclaredBodyOverLimitBeforeBodyRead() {
        MockServerHttpRequest oversized = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .header("Content-Length", "1048577")
                .build();

        assertThatThrownBy(() -> service.requireDeclaredBodyWithinLimit(oversized))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
                    assertThat(error.getReason()).isEqualTo("Тело вебхука превышает допустимый размер.");
                });
    }

    @Test
    void defaultSecretModeRequiresLoopbackRequest() {
        MockServerHttpRequest remote = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .remoteAddress(new java.net.InetSocketAddress("203.0.113.10", 443))
                .build();

        assertThat(service.usesDefaultSecret("your_jira_secret_token")).isTrue();
        assertThatThrownBy(() -> service.requireLoopbackWhenInsecureMode(remote, true, "jira"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getReason()).isEqualTo("Небезопасный режим вебхука разрешен только для локального адреса: jira");
                });

        MockServerHttpRequest local = MockServerHttpRequest.post("/api/v1/webhooks/jira")
                .remoteAddress(new java.net.InetSocketAddress("127.0.0.1", 8080))
                .build();
        service.requireLoopbackWhenInsecureMode(local, true, "jira");
    }

    @Test
    void defaultSecretModeDoesNotTrustOnlyLocalBindingAddress() {
        MockServerHttpRequest remoteToLocalBinding = MockServerHttpRequest.post("/api/v1/webhooks/github")
                .remoteAddress(new java.net.InetSocketAddress("203.0.113.10", 443))
                .localAddress(new java.net.InetSocketAddress("127.0.0.1", 8080))
                .build();

        assertThatThrownBy(() -> service.requireLoopbackWhenInsecureMode(remoteToLocalBinding, true, "github"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getReason()).isEqualTo("Небезопасный режим вебхука разрешен только для локального адреса: github");
                });
    }
}
