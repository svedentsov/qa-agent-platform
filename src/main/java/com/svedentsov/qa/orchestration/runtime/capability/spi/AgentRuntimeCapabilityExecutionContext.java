package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityExecutionContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.Map;
import java.util.UUID;

public record AgentRuntimeCapabilityExecutionContext(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId
) implements CapabilityExecutionContext {

    @Override
    public String operation() {
        return decision == null || decision.type() == null ? "" : decision.type().name();
    }

    @Override
    public String target() {
        return decision == null || decision.target() == null ? "" : decision.target();
    }

    @Override
    public Map<String, Object> arguments() {
        return AgentRuntimeDecisionArgumentsSnapshot.from(decision).values();
    }
}
