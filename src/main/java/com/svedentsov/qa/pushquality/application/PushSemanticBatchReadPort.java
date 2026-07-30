package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

/**
 * Project-scoped read boundary for one authorized private semantic batch.
 */
@FunctionalInterface
public interface PushSemanticBatchReadPort {

    Mono<PrivateSemanticBatch> read(PushSemanticBatchAccess access);
}
