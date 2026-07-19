package com.svedentsov.qa.orchestration.capability.spi;

/** Проверяемая общая часть результата возможности, пригодная для журнала и доказательств. */
public interface CapabilityExecutionResult {

    String capabilityName();

    String summary();
}
