package com.svedentsov.qa.orchestration.capability.spi;

/** Преобразует проверенный контекст в типизированные входные данные возможности. */
@FunctionalInterface
public interface CapabilityInputBinder<I, C extends CapabilityExecutionContext> {

    I bind(C context);
}
