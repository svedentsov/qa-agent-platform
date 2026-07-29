package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class DefaultAuditOutboxWriter implements AuditOutboxWriter {

    private final AuditEventFactory eventFactory;
    private final AuditOutboxRepository outboxRepository;

    public DefaultAuditOutboxWriter(AuditEventFactory eventFactory, AuditOutboxRepository outboxRepository) {
        this.eventFactory = eventFactory;
        this.outboxRepository = outboxRepository;
    }

    @Override
    public Mono<Void> enqueue(AuditEventDraft draft, TrustedAuditContext trustedContext) {
        return Mono.defer(() -> outboxRepository.enqueue(eventFactory.materialize(draft, trustedContext)));
    }

    @Override
    public Mono<Void> enqueueProjection(
            AuditEventDraft draft,
            TrustedAuditContext trustedContext
    ) {
        return Mono.defer(() -> outboxRepository.enqueue(
                eventFactory.materializeProjection(draft, trustedContext)
        ));
    }
}
