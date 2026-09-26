package com.svedentsov.qa.pushquality.application.port.identity;

import reactor.core.publisher.Mono;

/**
 * Resolves the trusted actor for the current execution context.
 */
public interface PushActorPort {

    /**
     * Emits the trusted actor identity or fails closed when the trusted context is absent.
     */
    Mono<PushActor> requireCurrentActor();
}
