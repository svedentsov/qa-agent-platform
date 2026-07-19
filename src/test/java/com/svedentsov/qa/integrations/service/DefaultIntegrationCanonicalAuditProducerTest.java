package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultIntegrationCanonicalAuditProducerTest {

    @Test
    void configurationEventContainsNoCredentialsOrEndpointPayload() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultIntegrationCanonicalAuditProducer producer = producer(writer, security);
        UUID integrationId = UUID.randomUUID();
        RequestIdentity user = RequestIdentity.authenticated(
                "admin", "user-1", List.of("ADMIN"), List.of("INTEGRATION_MANAGE"),
                List.of(), List.of()
        );

        security.runAs(user, producer.configurationUpdated(
                UUID.randomUUID(), Instant.parse("2026-07-16T12:00:00Z"),
                integrationId, "JIRA", false, true
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType()).isEqualTo("integration.configuration.updated");
        assertThat(draft.getValue().target().id()).isEqualTo(integrationId.toString());
        assertThat(draft.getValue().metadata()).containsEntry("integrationType", "JIRA");
        assertThat(draft.getValue().toString())
                .doesNotContain("token", "password", "baseUrl", "username", "customParams");
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.HUMAN);
    }

    @Test
    void schedulerDeliveryFailureUsesSystemActorAndMachineCodeOnly() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        DefaultIntegrationCanonicalAuditProducer producer = producer(
                writer, new SecurityContextAccessor("")
        );

        producer.deliveryFailed(
                UUID.randomUUID(), Instant.parse("2026-07-16T12:00:00Z"),
                UUID.randomUUID(), "CONFLUENCE", "connection timeout"
        ).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType()).isEqualTo("integration.delivery.failed");
        assertThat(draft.getValue().reasonCode()).isEqualTo("CONNECTION_TIMEOUT");
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(context.getValue().actor().id()).isEqualTo("integration-scheduler");
    }

    private DefaultIntegrationCanonicalAuditProducer producer(
            AuditOutboxWriter writer,
            SecurityContextAccessor security
    ) {
        return new DefaultIntegrationCanonicalAuditProducer(
                writer,
                new AuditTrustedContextResolver(security)
        );
    }
}
