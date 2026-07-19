package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityInputSchema;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.Set;

public record AgentRuntimeCapabilityDefinition(
        AgentCapability capability,
        Set<AgentRuntimeDecisionType> acceptedDecisionTypes,
        AgentCapabilityInputSchema inputSchema
) implements CapabilityDefinition {
    public AgentRuntimeCapabilityDefinition {
        if (capability == null) throw new IllegalArgumentException("Capability definition is required");
        acceptedDecisionTypes = Set.copyOf(acceptedDecisionTypes == null ? Set.of() : acceptedDecisionTypes);
        if (acceptedDecisionTypes.isEmpty()) throw new IllegalArgumentException("At least one accepted decision type is required");
        inputSchema = inputSchema == null ? AgentCapabilityInputSchema.from(capability) : inputSchema;
    }

    public String name() {
        return capability.name();
    }

    @Override
    public Set<String> acceptedOperations() {
        return acceptedDecisionTypes.stream()
                .map(Enum::name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public String inputSchemaFingerprint() {
        return inputSchema.fingerprint();
    }
}
