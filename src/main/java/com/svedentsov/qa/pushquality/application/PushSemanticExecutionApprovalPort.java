package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Authoritative persistence check for one approval and one private batch.
 */
@FunctionalInterface
public interface PushSemanticExecutionApprovalPort {

    Mono<Void> requireActive(
            UUID approvalId,
            PushSemanticBatchAccess batchAccess
    );
}
