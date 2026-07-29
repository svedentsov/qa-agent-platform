package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import reactor.core.publisher.Mono;

public interface AuditOutboxWriter {

    Mono<Void> enqueue(AuditEventDraft draft, TrustedAuditContext trustedContext);

    /**
     * Enqueues a byte-stable projection keyed by its immutable source
     * identity. Implementations that do not support deterministic
     * materialization retain the regular enqueue behavior.
     */
    default Mono<Void> enqueueProjection(
            AuditEventDraft draft,
            TrustedAuditContext trustedContext
    ) {
        return enqueue(draft, trustedContext);
    }
}
