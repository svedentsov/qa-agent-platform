package com.svedentsov.qa.shared.audit.spi;

import reactor.core.publisher.Mono;

/** Persists independent runtime-completeness source facts without exposing Audit internals. */
@FunctionalInterface
public interface AuditRuntimeSourceReceiptWriter {

    Mono<Void> register(AuditRuntimeSourceReceipt receipt);

    /**
     * Registers a receipt inside an already established business transaction.
     *
     * <p>Persistent implementations that normally isolate receipt commits
     * must override this method. The default preserves compatibility for
     * isolated and non-persistent adapters.</p>
     */
    default Mono<Void> registerInCurrentTransaction(
            AuditRuntimeSourceReceipt receipt
    ) {
        return register(receipt);
    }

    static AuditRuntimeSourceReceiptWriter noopForIsolatedTests() {
        return ignored -> Mono.empty();
    }

    static AuditRuntimeSourceReceiptWriter failClosedUnconfigured() {
        return ignored -> Mono.error(new IllegalStateException(
                "Audit runtime source receipt writer is not configured"
        ));
    }
}
