package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AlertNotification;
import com.svedentsov.qa.agentops.domain.alerting.repository.AlertNotificationRepository;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsAlertNotificationServiceSecurityTest {

    private static final UUID ALERT_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");

    @Mock
    private AlertNotificationRepository notificationRepository;

    @Mock
    private OutboundUriPolicy outboundUriPolicy;

    private AtomicInteger exchangeCount;
    private AtomicReference<URI> requestedUri;
    private AtomicReference<AlertNotification> savedNotification;
    private AgentOpsAlertNotificationService service;

    @BeforeEach
    void setUp() {
        exchangeCount = new AtomicInteger();
        requestedUri = new AtomicReference<>();
        savedNotification = new AtomicReference<>();
        ExchangeFunction exchange = request -> {
            exchangeCount.incrementAndGet();
            requestedUri.set(request.url());
            return Mono.just(ClientResponse.create(HttpStatus.NO_CONTENT).build());
        };
        when(notificationRepository.save(any(AlertNotification.class))).thenAnswer(invocation -> {
            AlertNotification notification = invocation.getArgument(0);
            savedNotification.set(notification);
            return Mono.just(notification);
        });
        service = new AgentOpsAlertNotificationService(
                notificationRepository,
                WebClient.builder().exchangeFunction(exchange),
                outboundUriPolicy
        );
    }

    @Test
    void rejectsWebhookBeforeNetworkAccessWhenOutboundPolicyDeniesTarget() {
        String target = "http://127.0.0.1:5432/internal";
        when(outboundUriPolicy.requireAllowed(eq(target), eq("AgentOps alert webhook")))
                .thenReturn(Mono.error(new IllegalArgumentException("destination rejected")));

        StepVerifier.create(service.notifyTargets(alert(), List.of(target), "initial"))
                .verifyComplete();

        assertThat(exchangeCount).hasValue(0);
        assertThat(savedNotification.get())
                .extracting(
                        AlertNotification::getChannel,
                        AlertNotification::getRecipient,
                        AlertNotification::getStatus,
                        AlertNotification::getErrorMessage
                )
                .containsExactly("webhook", "webhook:rejected", "failed", "outbound_policy_rejected");
        assertThat(savedNotification.get().getRecipient()).doesNotContain("127.0.0.1", "/internal");
    }

    @Test
    void deliversOnlyValidatedUriAndDoesNotPersistSecretPath() {
        String target = "https://alerts.example.test/hooks/secret-material";
        URI validated = URI.create(target);
        when(outboundUriPolicy.requireAllowed(eq(target), eq("AgentOps alert webhook")))
                .thenReturn(Mono.just(validated));

        StepVerifier.create(service.notifyTargets(alert(), List.of(target), "initial"))
                .verifyComplete();

        assertThat(exchangeCount).hasValue(1);
        assertThat(requestedUri.get()).isEqualTo(validated);
        assertThat(savedNotification.get())
                .extracting(
                        AlertNotification::getChannel,
                        AlertNotification::getRecipient,
                        AlertNotification::getStatus,
                        AlertNotification::getErrorMessage
                )
                .containsExactly("webhook", "webhook:https://alerts.example.test", "sent", null);
        assertThat(savedNotification.get().getRecipient()).doesNotContain("secret-material");
    }

    private AgentAlert alert() {
        return AgentAlert.builder()
                .id(ALERT_ID)
                .alertType("SECURITY")
                .severity("WARNING")
                .status("ACTIVE")
                .title("Security alert")
                .message("A security boundary rejected an operation")
                .build();
    }
}
