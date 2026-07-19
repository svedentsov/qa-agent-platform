package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityInputBinder;

@FunctionalInterface
public interface AgentRuntimeCapabilityInputBinder<I>
        extends CapabilityInputBinder<I, AgentRuntimeCapabilityExecutionContext> {
}
