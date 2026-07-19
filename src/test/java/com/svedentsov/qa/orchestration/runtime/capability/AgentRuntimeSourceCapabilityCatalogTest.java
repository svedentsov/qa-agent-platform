package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolDefinitions;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSourceCapabilityCatalogTest {

    @Test
    void allFourSourceToolsAreAlwaysVisibleRuntimeActionsWithTheirExactInputSchemas() {
        Map<String, AgentCapability> capabilities = new AgentRuntimeCoreCapabilityFactory()
                .build(CapabilityProfile.AGENT)
                .stream()
                .collect(Collectors.toMap(AgentCapability::name, Function.identity()));

        SourceToolDefinitions.all().forEach(definition -> {
            AgentCapability capability = capabilities.get(definition.runtimeDecisionType());
            assertThat(capability).isNotNull();
            assertThat(capability.type()).isEqualTo(AgentCapabilityType.RUNTIME_ACTION);
            assertThat(capability.coreVisible()).isTrue();
            assertThat(capability.deferrable()).isFalse();
            assertThat(capability.availability().isAvailable()).isTrue();
            assertThat(capability.tags()).contains("always-visible", "source");
            assertThat(AgentCapabilityInputSchema.from(capability).schema())
                    .isEqualTo(definition.inputSchema());
        });
    }
}
