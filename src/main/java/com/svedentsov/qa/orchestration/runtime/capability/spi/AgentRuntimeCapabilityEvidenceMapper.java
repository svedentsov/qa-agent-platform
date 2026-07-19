package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityEvidenceMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

@FunctionalInterface
public interface AgentRuntimeCapabilityEvidenceMapper<O> extends CapabilityEvidenceMapper<
        O,
        AgentRuntimeObservation,
        AgentRuntimeCapabilityExecutionContext
> {

    AgentRuntimeObservation toObservation(O output, AgentRuntimeCapabilityExecutionContext context);

    @Override
    default AgentRuntimeObservation toResult(
            O output,
            AgentRuntimeCapabilityExecutionContext context
    ) {
        return toObservation(output, context);
    }
}
