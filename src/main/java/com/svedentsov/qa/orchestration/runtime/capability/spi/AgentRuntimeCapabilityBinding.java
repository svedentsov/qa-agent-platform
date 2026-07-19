package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityBinding;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentRuntimeCapabilityBinding extends CapabilityBinding<
        AgentRuntimeCapabilityDefinition,
        AgentRuntimeCapabilityExecutionContext,
        AgentRuntimeObservation
> {
    /** Reactor context marker: the central resilience boundary owns retry/error mapping. */
    String RESILIENCE_MANAGED_CONTEXT_KEY = AgentRuntimeCapabilityBinding.class.getName() + ".resilience-managed";

    AgentRuntimeCapabilityDefinition definition();
    Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId);

    /**
     * Marks the single internal binding that handles a decision type when no exact named extension matched.
     * User extensions keep the default and are always resolved by their declared name.
     */
    default boolean decisionTypeFallback() {
        return false;
    }

    /** True only when policy, input binding, execution and evidence mapping are all explicit. */
    default boolean mandatoryStagesBound() {
        return false;
    }

    @Override
    default Mono<AgentRuntimeObservation> execute(AgentRuntimeCapabilityExecutionContext context) {
        return execute(context.decision(), context.state(), context.taskId());
    }
}
