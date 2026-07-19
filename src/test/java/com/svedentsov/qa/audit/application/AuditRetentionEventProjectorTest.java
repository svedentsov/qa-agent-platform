package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditRetentionEventProjectorTest {

    @Test
    void createsDeterministicAggregateSelfEventWithoutDeletedEventIds() {
        AuditEventStore store = mock(AuditEventStore.class);
        when(store.append(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());
        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "test"
        );
        AuditRetentionEventProjector projector = new AuditRetentionEventProjector(
                factory,
                store,
                new AuditTrustedContextResolver(mock(SecurityContextAccessor.class))
        );
        AuditRetentionPurgeReceipt receipt = new AuditRetentionPurgeReceipt(
                UUID.fromString("41800000-0000-4000-8000-000000000001"),
                UUID.fromString("41800000-0000-4000-8000-000000000002"),
                "SYSTEM_OPERATION",
                7,
                Instant.parse("2026-06-01T00:00:00Z"),
                42,
                "c".repeat(64),
                "security-operations",
                Instant.parse("2026-07-16T00:00:00Z")
        );

        StepVerifier.create(projector.project(receipt)).verifyComplete();

        ArgumentCaptor<AuditEventEnvelope> captor = ArgumentCaptor.forClass(AuditEventEnvelope.class);
        verify(store).append(captor.capture());
        AuditEventEnvelope event = captor.getValue();
        assertThat(event.eventType()).isEqualTo("audit.retention.completed");
        assertThat(event.actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(event.actor().id()).isEqualTo("audit-retention");
        assertThat(event.source().system()).isEqualTo("audit_retention");
        assertThat(event.source().recordId()).isEqualTo(receipt.runId().toString());
        assertThat(event.metadata()).containsEntry("eventCount", 42)
                .containsEntry("manifestDigest", "c".repeat(64))
                .containsEntry("policyVersion", 7L);
        assertThat(factory.serialize(event)).doesNotContain("deletedEvent", "eventIds");
    }
}
