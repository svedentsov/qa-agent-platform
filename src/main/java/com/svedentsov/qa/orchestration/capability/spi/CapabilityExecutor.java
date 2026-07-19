package com.svedentsov.qa.orchestration.capability.spi;

import reactor.core.publisher.Mono;

/** Асинхронный типизированный исполнитель одной возможности. */
@FunctionalInterface
public interface CapabilityExecutor<I, O, C extends CapabilityExecutionContext> {

    Mono<O> execute(I input, C context);
}
