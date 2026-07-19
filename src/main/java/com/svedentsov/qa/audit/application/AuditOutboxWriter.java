package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import reactor.core.publisher.Mono;

public interface AuditOutboxWriter {

    Mono<Void> enqueue(AuditEventDraft draft, TrustedAuditContext trustedContext);
}
