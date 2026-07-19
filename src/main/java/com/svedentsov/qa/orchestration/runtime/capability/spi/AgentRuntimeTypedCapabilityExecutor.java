package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityExecutor;

@FunctionalInterface
public interface AgentRuntimeTypedCapabilityExecutor<I, O>
        extends CapabilityExecutor<I, O, AgentRuntimeCapabilityExecutionContext> {
}
