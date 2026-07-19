package com.svedentsov.qa.audit.application;

import reactor.core.publisher.Mono;

/** Persists independent runtime-completeness source facts. */
public interface AuditRuntimeSourceReceiptWriter {

    Mono<Void> register(AuditRuntimeSourceReceipt receipt);

    static AuditRuntimeSourceReceiptWriter noopForIsolatedTests() {
        return ignored -> Mono.empty();
    }

    static AuditRuntimeSourceReceiptWriter failClosedUnconfigured() {
        return ignored -> Mono.error(new IllegalStateException(
                "Audit runtime source receipt writer is not configured"
        ));
    }
}
