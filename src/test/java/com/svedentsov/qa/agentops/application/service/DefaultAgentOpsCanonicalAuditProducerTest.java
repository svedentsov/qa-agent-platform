package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.audit.application.AgentOpsCanonicalAuditMapper;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultAgentOpsCanonicalAuditProducerTest {

    @Test
    void supportedSourceIsWrittenSynchronouslyWithTrustedInitiator() {
        AuditEventWriter writer = mock(AuditEventWriter.class);
        when(writer.append(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultAgentOpsCanonicalAuditProducer producer = new DefaultAgentOpsCanonicalAuditProducer(
                new AgentOpsCanonicalAuditMapper(new AuditTrustedContextResolver(security)),
                new AuditTrustedContextResolver(security),
                writer,
                Clock.fixed(Instant.parse("2026-07-16T12:00:00Z"), ZoneOffset.UTC),
                new SimpleMeterRegistry()
        );
        AgentOpsAuditEvent source = source("run_completed");
        RequestIdentity identity = RequestIdentity.authenticated(
                "admin", "user-1", List.of("ADMIN"), List.of("AGENTOPS_MANAGE"),
                List.of(), List.of()
        );

        security.runAs(identity, producer.emit(source)).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).append(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType()).isEqualTo("agent.run.completed");
        assertThat(draft.getValue().source().recordId()).isEqualTo(source.getId().toString());
        assertThat(context.getValue().initiator().id()).isEqualTo("user-1");
    }

    @Test
    void unsupportedLegacyActionIsExplicitlySkippedWithoutResolvingIdentity() {
        AuditEventWriter writer = mock(AuditEventWriter.class);
        SecurityContextAccessor security = new SecurityContextAccessor("");
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DefaultAgentOpsCanonicalAuditProducer producer = new DefaultAgentOpsCanonicalAuditProducer(
                new AgentOpsCanonicalAuditMapper(new AuditTrustedContextResolver(security)),
                new AuditTrustedContextResolver(security),
                writer,
                Clock.systemUTC(),
                registry
        );

        producer.emit(source("monitoring_pause_requested")).block();

        verify(writer, never()).append(any(), any());
        assertThat(registry.counter("audit.agentops.producer.unsupported").count()).isEqualTo(1D);
    }

    private AgentOpsAuditEvent source(String action) {
        return AgentOpsAuditEvent.builder()
                .id(UUID.randomUUID())
                .projectId(UUID.randomUUID())
                .entityType("agentops_run")
                .entityId(UUID.randomUUID())
                .action(action)
                .actor("must-not-be-trusted")
                .details(io.r2dbc.postgresql.codec.Json.of("{\"comment\":\"PRIVATE\"}"))
                .createdAt(OffsetDateTime.parse("2026-07-16T12:00:00Z"))
                .build();
    }
}
