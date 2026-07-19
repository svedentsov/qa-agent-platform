package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityPolicy;

@FunctionalInterface
public interface AgentRuntimeCapabilityPolicy<I>
        extends CapabilityPolicy<I, AgentRuntimeCapabilityExecutionContext> {

    @Override
    AgentRuntimeCapabilityPolicyDecision evaluate(I input, AgentRuntimeCapabilityExecutionContext context);
}
