package com.svedentsov.qa.orchestration.capability.spi;

/** Проверяет типизированный вход до передачи исполнителю. */
@FunctionalInterface
public interface CapabilityPolicy<I, C extends CapabilityExecutionContext> {

    CapabilityPolicyDecision evaluate(I input, C context);
}
