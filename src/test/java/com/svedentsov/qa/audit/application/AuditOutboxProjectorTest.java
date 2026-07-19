package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRecord;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditOutboxProjectorTest {

    private static final Instant NOW = Instant.parse("2026-07-16T12:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000501");
    private static final UUID OUTBOX_ID = UUID.fromString("00000000-0000-0000-0000-000000000502");
    private static final UUID CLAIM = UUID.fromString("00000000-0000-0000-0000-000000000503");

    @Test
    void projectsAndAcknowledgesAValidCanonicalEnvelope() {
        ObjectMapper mapper = mapper();
        AuditEventFactory factory = factory(mapper);
        var event = event(factory);
        AuditOutboxRecord record = new AuditOutboxRecord(
                OUTBOX_ID, EVENT_ID, event.eventType(), factory.serialize(event), 1, CLAIM
        );
        AuditOutboxRepository outbox = mock(AuditOutboxRepository.class);
        AuditEventStore store = mock(AuditEventStore.class);
        when(outbox.claimBatch("worker-1", 10, Duration.ofSeconds(30))).thenReturn(Flux.just(record));
        when(store.append(event)).thenReturn(Mono.empty());
        when(outbox.markPublished(record)).thenReturn(Mono.just(true));
        AuditOutboxProjector projector = new AuditOutboxProjector(
                outbox, store, factory, mapper, Clock.fixed(NOW, ZoneOffset.UTC), 5
        );

        StepVerifier.create(projector.projectBatch("worker-1", 10, Duration.ofSeconds(30)))
                .expectNext(1L)
                .verifyComplete();
        verify(store).append(event);
        verify(outbox).markPublished(record);
    }

    @Test
    void quarantinesTamperedPayloadAtAttemptLimitWithoutAppending() {
        ObjectMapper mapper = mapper();
        AuditEventFactory factory = factory(mapper);
        var event = event(factory);
        String tampered = factory.serialize(event)
                .replace("\"outcome\":\"FAILURE\"", "\"outcome\":\"SUCCESS\"");
        AuditOutboxRecord record = new AuditOutboxRecord(
                OUTBOX_ID, EVENT_ID, event.eventType(), tampered, 5, CLAIM
        );
        AuditOutboxRepository outbox = mock(AuditOutboxRepository.class);
        AuditEventStore store = mock(AuditEventStore.class);
        when(outbox.claimBatch("worker-1", 10, Duration.ofSeconds(30))).thenReturn(Flux.just(record));
        when(outbox.markFailed(any(), anyString(), any(), anyBoolean())).thenReturn(Mono.just(true));
        AuditOutboxProjector projector = new AuditOutboxProjector(
                outbox, store, factory, mapper, Clock.fixed(NOW, ZoneOffset.UTC), 5
        );

        StepVerifier.create(projector.projectBatch("worker-1", 10, Duration.ofSeconds(30)))
                .expectNext(0L)
                .verifyComplete();
        verify(store, never()).append(any());
        verify(outbox).markFailed(record, "IllegalStateException", NOW.plusSeconds(16), true);
    }

    private ObjectMapper mapper() {
        return new ObjectMapper().findAndRegisterModules();
    }

    private AuditEventFactory factory(ObjectMapper mapper) {
        return new AuditEventFactory(
                mapper, "test", Clock.fixed(NOW, ZoneOffset.UTC), () -> EVENT_ID
        );
    }

    private com.svedentsov.qa.audit.domain.AuditEventEnvelope event(AuditEventFactory factory) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed", (short) 1, NOW, AuditOutcome.FAILURE,
                "INVALID_CREDENTIALS", null,
                new AuditTarget("USER_LOGIN", "masked:alice", "a***e"),
                new AuditSource("auth", "login_attempt", "attempt-501", 0, AuditProvenance.NATIVE),
                List.of(), Map.of("failureCode", "INVALID_CREDENTIALS")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "user-1", "Alice"),
                null, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
        return factory.materialize(draft, context);
    }
}
