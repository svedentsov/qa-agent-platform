package com.svedentsov.qa.orchestration.capability.spi;

import reactor.core.publisher.Mono;

/** Полная исполняемая связь определения, контекста и проверяемого результата. */
public interface CapabilityBinding<
        D extends CapabilityDefinition,
        C extends CapabilityExecutionContext,
        R extends CapabilityExecutionResult
> {

    D definition();

    Mono<R> execute(C context);
}
