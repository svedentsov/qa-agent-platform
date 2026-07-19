package com.svedentsov.qa.shared.config;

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

class DefaultSystemSettingsCanonicalAuditProducerTest {

    @Test
    void emitsOnlyConfigurationKeyAndStateNeverValue() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultSystemSettingsCanonicalAuditProducer producer =
                new DefaultSystemSettingsCanonicalAuditProducer(
                        writer,
                        new AuditTrustedContextResolver(security)
                );
        RequestIdentity identity = RequestIdentity.authenticated(
                "admin", "user-1", List.of("ADMIN"), List.of("SYSTEM_SETTINGS_MANAGE"),
                List.of(), List.of()
        );

        security.runAs(identity, producer.settingUpdated(
                UUID.randomUUID(), Instant.parse("2026-07-16T12:00:00Z"),
                "app.integrations.jira.token", true
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType()).isEqualTo("system.settings.updated");
        assertThat(draft.getValue().metadata()).containsKey("configurationKeys");
        assertThat(draft.getValue().toString())
                .contains("app.integrations.jira.token")
                .doesNotContain("password-value", "Bearer ", "encrypted");
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.HUMAN);
        assertThat(context.getValue().actor().id()).isEqualTo("user-1");
    }

    @Test
    void classifiesServerInternalCallerAsService() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultSystemSettingsCanonicalAuditProducer producer =
                new DefaultSystemSettingsCanonicalAuditProducer(
                        writer,
                        new AuditTrustedContextResolver(security)
                );
        RequestIdentity service = new RequestIdentity(
                "settings-operator", "service:settings", List.of(), List.of()
        );

        security.runAs(service, producer.settingsReset(UUID.randomUUID(), Instant.now())).block();

        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(any(), context.capture());
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.SERVICE);
        assertThat(context.getValue().initiator()).isNull();
    }
}
