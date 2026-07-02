package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentCapabilityTest {

    @Test
    void preservesNullableJsonMetadataDuringDeepCopy() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("nestedOptional", null);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("optional", null);
        metadata.put("nested", nested);

        AgentCapability capability = new AgentCapability(
                "custom-agent",
                AgentCapabilityType.RUNTIME_ACTION,
                "Пользовательский агент",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of("custom")
        );

        assertThat(capability.metadata()).containsEntry("optional", null);
        assertThat(((Map<?, ?>) capability.metadata().get("nested")).get("nestedOptional")).isNull();
        assertThatThrownBy(() -> capability.metadata().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
