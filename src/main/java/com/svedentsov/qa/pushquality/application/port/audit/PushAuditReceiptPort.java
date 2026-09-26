package com.svedentsov.qa.pushquality.application.port.audit;

import reactor.core.publisher.Mono;

/** Registers a Push Quality audit receipt inside the caller's transaction. */
@FunctionalInterface
public interface PushAuditReceiptPort {

    Mono<Void> registerInCurrentTransaction(PushAuditReceipt receipt);
}
