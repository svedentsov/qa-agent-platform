package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import reactor.core.publisher.Mono;

public interface AuditEventStore {

    Mono<Void> append(AuditEventEnvelope event);
}
