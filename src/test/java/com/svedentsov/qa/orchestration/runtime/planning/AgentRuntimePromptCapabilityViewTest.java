package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimePromptCapabilityViewTest {

    @Test
    void fromKeepsOnlyPlannerVisibleCapabilityFields() throws Exception {
        AgentCapability capability = new AgentCapability(
                "root-cause-analyzer",
                AgentCapabilityType.TOOL_AGENT,
                "Находит первопричину падения теста",
                CapabilityProfile.AGENT,
                true,
                false,
                true,
                CapabilityAvailability.available(),
                Map.of("secretMetadata", "SECRET_INTERNAL_VALUE"),
                List.of("debug")
        );

        AgentRuntimePromptCapabilityView view = AgentRuntimePromptCapabilityView.from(capability);
        String json = new ObjectMapper().writeValueAsString(view);

        assertThat(view.name()).isEqualTo("root-cause-analyzer");
        assertThat(view.type()).isEqualTo("TOOL_AGENT");
        assertThat(view.description()).isEqualTo("Находит первопричину падения теста");
        assertThat(view.requiresApproval()).isTrue();
        assertThat(view.available()).isTrue();
        assertThat(json)
                .contains("root-cause-analyzer")
                .doesNotContain("secretMetadata")
                .doesNotContain("SECRET_INTERNAL_VALUE")
                .doesNotContain("debug");
    }
}
