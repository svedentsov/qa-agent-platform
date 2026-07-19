package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

final class AgentRuntimeCapabilityDispatcher {

    private final AgentRuntimeCapabilityRegistry registry;

    AgentRuntimeCapabilityDispatcher(AgentRuntimeCapabilityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    Optional<Mono<AgentRuntimeObservation>> dispatch(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        return registry.execute(decision, state, taskId);
    }
}
