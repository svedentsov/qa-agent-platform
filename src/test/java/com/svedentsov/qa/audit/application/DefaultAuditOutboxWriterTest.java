package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultAuditOutboxWriterTest {

    @Test
    void projectionEnqueueUsesDeterministicSourceMaterialization() {
        AuditEventFactory eventFactory = mock(AuditEventFactory.class);
        AuditOutboxRepository repository =
                mock(AuditOutboxRepository.class);
        AuditEventDraft draft = mock(AuditEventDraft.class);
        TrustedAuditContext context = mock(TrustedAuditContext.class);
        AuditEventEnvelope envelope = mock(AuditEventEnvelope.class);
        when(eventFactory.materializeProjection(draft, context))
                .thenReturn(envelope);
        when(repository.enqueue(envelope)).thenReturn(Mono.empty());
        DefaultAuditOutboxWriter writer =
                new DefaultAuditOutboxWriter(eventFactory, repository);

        StepVerifier.create(writer.enqueueProjection(draft, context))
                .verifyComplete();

        verify(eventFactory).materializeProjection(draft, context);
        verify(eventFactory, never()).materialize(draft, context);
        verify(repository).enqueue(envelope);
    }
}
