package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimePlannerCapabilityLookupTest {

    private final AgentRuntimePlannerCapabilityLookup lookup = new AgentRuntimePlannerCapabilityLookup();

    @Test
    void matchesAvailableSkillByStringifiedMetadataAliases() {
        AgentCapability skill = skill("skill:numeric", false, CapabilityAvailability.available(), Map.of(
                "id", 42,
                "name", "regression-generator"
        ));
        AgentCapabilityCatalog catalog = catalog(skill);

        assertThat(lookup.knownSkillCapabilityName(catalog, "42")).isEqualTo("skill:numeric");
        assertThat(lookup.knownSkillCapabilityName(catalog, "regression-generator")).isEqualTo("skill:numeric");
    }

    @Test
    void ignoresApprovalRequiredOrUnavailableSkillAliases() {
        AgentCapability approvalSkill = skill("skill:approval", true, CapabilityAvailability.available(), Map.of("id", "approval-id"));
        AgentCapability unavailableSkill = skill("skill:offline", false, CapabilityAvailability.unavailable("offline"), Map.of("id", "offline-id"));
        AgentCapabilityCatalog catalog = catalog(approvalSkill, unavailableSkill);

        assertThat(lookup.knownSkillCapabilityName(catalog, "approval-id")).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, "offline-id")).isNull();
    }

    private AgentCapabilityCatalog catalog(AgentCapability... visible) {
        return new AgentCapabilityCatalog(
                1L,
                CapabilityProfile.AGENT,
                Instant.EPOCH,
                List.of(visible),
                List.of()
        );
    }

    private AgentCapability skill(
            String name,
            boolean requiresApproval,
            CapabilityAvailability availability,
            Map<String, Object> metadata
    ) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SKILL,
                "Test skill",
                CapabilityProfile.AGENT,
                true,
                false,
                requiresApproval,
                availability,
                metadata,
                List.of("test")
        );
    }
}

