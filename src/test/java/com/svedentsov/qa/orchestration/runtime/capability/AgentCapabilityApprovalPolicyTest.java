package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentCapabilityApprovalPolicyTest {

    @Test
    void acceptsEitherDefinitionOrPolicyApprovalAndRejectsMissingApproval() {
        assertThat(AgentCapabilityApprovalPolicy.requiresApproval(definition(true, AgentPolicy.none())))
                .isTrue();
        assertThat(AgentCapabilityApprovalPolicy.requiresApproval(definition(false, policy(true))))
                .isTrue();
        assertThat(AgentCapabilityApprovalPolicy.requiresApproval(definition(false, AgentPolicy.none())))
                .isFalse();
    }

    @Test
    void treatsLegacyNullPolicyAsNotRequiringApproval() {
        AgentDefinition legacy = mock(AgentDefinition.class);
        when(legacy.requiresApproval()).thenReturn(false);
        when(legacy.policy()).thenReturn(null);

        assertThat(AgentCapabilityApprovalPolicy.requiresApproval(legacy)).isFalse();
    }

    private AgentDefinition definition(boolean requiresApproval, AgentPolicy policy) {
        return new AgentDefinition(
                "agent",
                "agent",
                "example.Agent",
                AgentLevel.L3,
                null,
                List.of(),
                null,
                "1.0.0",
                "platform",
                null,
                null,
                policy,
                List.of(),
                List.of(),
                requiresApproval,
                null,
                null,
                null,
                null
        );
    }

    private AgentPolicy policy(boolean requiresApproval) {
        return new AgentPolicy(requiresApproval, "LOW", List.of(), List.of(), List.of(), List.of());
    }
}
