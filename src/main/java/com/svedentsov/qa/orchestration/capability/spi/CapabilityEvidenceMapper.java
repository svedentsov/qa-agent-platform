package com.svedentsov.qa.orchestration.capability.spi;

/** Преобразует сырой выход исполнителя в сохраняемый проверяемый результат. */
@FunctionalInterface
public interface CapabilityEvidenceMapper<
        O,
        R extends CapabilityExecutionResult,
        C extends CapabilityExecutionContext
> {

    R toResult(O output, C context);
}
