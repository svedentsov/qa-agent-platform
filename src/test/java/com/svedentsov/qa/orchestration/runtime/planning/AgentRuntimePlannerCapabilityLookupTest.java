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

    @Test
    void rejectsMissingCatalogsAndTargetsAcrossEveryLookup() {
        AgentCapabilityCatalog catalog = catalog(skill(
                "skill:test", false, CapabilityAvailability.available(), Map.of()));

        assertThat(lookup.executableAgent(null, "agent")).isFalse();
        assertThat(lookup.executableAgent(catalog, null)).isFalse();
        assertThat(lookup.executableAgent(catalog, " ")).isFalse();
        assertThat(lookup.knownAgentTarget(null, "agent")).isFalse();
        assertThat(lookup.knownAgentTarget(catalog, null)).isFalse();
        assertThat(lookup.knownAgentTarget(catalog, " ")).isFalse();
        assertThat(lookup.knownCapability(null, "skill:test")).isFalse();
        assertThat(lookup.knownCapability(catalog, null)).isFalse();
        assertThat(lookup.knownCapability(catalog, " ")).isFalse();
        assertThat(lookup.knownSkillCapabilityName(null, "skill:test")).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, null)).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, " ")).isNull();
        assertThat(lookup.executablePipeline(null, "pipeline")).isFalse();
        assertThat(lookup.executablePipeline(catalog, null)).isFalse();
        assertThat(lookup.executablePipeline(catalog, " ")).isFalse();
        assertThat(lookup.knownPipelineTarget(null, "pipeline")).isFalse();
        assertThat(lookup.knownPipelineTarget(catalog, null)).isFalse();
        assertThat(lookup.knownPipelineTarget(catalog, " ")).isFalse();
        assertThat(lookup.knownCapabilityNames(null)).isEmpty();
        assertThat(lookup.executableAgentNames(null)).isEmpty();
        assertThat(lookup.executablePipelineNames(null)).isEmpty();
        assertThat(lookup.knownSkillNames(null)).isEmpty();
    }

    @Test
    void resolvesExecutableAgentsFromVisibleAndDeferrableCatalogSegments() {
        AgentCapability system = capability(
                "system-agent", AgentCapabilityType.SYSTEM_AGENT, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapability tool = capability(
                "tool-agent", AgentCapabilityType.TOOL_AGENT, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapability custom = capability(
                "custom-agent", AgentCapabilityType.CUSTOM_AGENT, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapability offline = capability(
                "offline-agent", AgentCapabilityType.SYSTEM_AGENT, false,
                CapabilityAvailability.unavailable("offline"), Map.of());
        AgentCapability action = capability(
                "runtime-action", AgentCapabilityType.RUNTIME_ACTION, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapabilityCatalog catalog = catalog(
                List.of(system, offline, action), List.of(tool, custom));

        assertThat(lookup.executableAgent(catalog, "system-agent")).isTrue();
        assertThat(lookup.executableAgent(catalog, "tool-agent")).isTrue();
        assertThat(lookup.executableAgent(catalog, "custom-agent")).isTrue();
        assertThat(lookup.executableAgent(catalog, "offline-agent")).isFalse();
        assertThat(lookup.executableAgent(catalog, "runtime-action")).isFalse();
        assertThat(lookup.knownAgentTarget(catalog, "offline-agent")).isTrue();
        assertThat(lookup.knownAgentTarget(catalog, "runtime-action")).isFalse();
        assertThat(lookup.knownAgentTarget(catalog, "missing")).isFalse();
        assertThat(lookup.knownCapability(catalog, "system-agent")).isTrue();
        assertThat(lookup.knownCapability(catalog, "custom-agent")).isTrue();
        assertThat(lookup.knownCapability(catalog, "missing")).isFalse();
        assertThat(lookup.executableAgentNames(catalog))
                .containsExactly("custom-agent", "system-agent", "tool-agent");
        assertThat(lookup.knownCapabilityNames(catalog))
                .containsExactly("custom-agent", "offline-agent", "runtime-action", "system-agent", "tool-agent");
    }

    @Test
    void resolvesPipelinesWithoutConfusingThemWithOtherCapabilities() {
        AgentCapability visible = capability(
                "pipeline-visible", AgentCapabilityType.PIPELINE, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapability deferrable = capability(
                "pipeline-deferred", AgentCapabilityType.PIPELINE, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapability offline = capability(
                "pipeline-offline", AgentCapabilityType.PIPELINE, false,
                CapabilityAvailability.unavailable("offline"), Map.of());
        AgentCapability agent = capability(
                "agent", AgentCapabilityType.SYSTEM_AGENT, false,
                CapabilityAvailability.available(), Map.of());
        AgentCapabilityCatalog catalog = catalog(List.of(visible, offline, agent), List.of(deferrable));

        assertThat(lookup.executablePipeline(catalog, "pipeline-visible")).isTrue();
        assertThat(lookup.executablePipeline(catalog, "pipeline-deferred")).isTrue();
        assertThat(lookup.executablePipeline(catalog, "pipeline-offline")).isFalse();
        assertThat(lookup.executablePipeline(catalog, "agent")).isFalse();
        assertThat(lookup.knownPipelineTarget(catalog, "pipeline-offline")).isTrue();
        assertThat(lookup.knownPipelineTarget(catalog, "agent")).isFalse();
        assertThat(lookup.knownPipelineTarget(catalog, "missing")).isFalse();
        assertThat(lookup.executablePipelineNames(catalog))
                .containsExactly("pipeline-deferred", "pipeline-visible");
    }

    @Test
    void skillLookupSupportsCanonicalNamePrefixAndMetadataButOnlyForExecutableSkills() {
        AgentCapability exact = skill(
                "skill:exact", false, CapabilityAvailability.available(), Map.of("id", "id-exact"));
        AgentCapability plain = skill(
                "plain-skill", false, CapabilityAvailability.available(), Map.of("name", "alias-name"));
        AgentCapability approval = skill(
                "skill:approval", true, CapabilityAvailability.available(), Map.of());
        AgentCapability offline = skill(
                "skill:offline", false, CapabilityAvailability.unavailable("offline"), Map.of());
        AgentCapability nonSkill = capability(
                "skill:agent-shaped", AgentCapabilityType.SYSTEM_AGENT, false,
                CapabilityAvailability.available(), Map.of("id", "not-a-skill"));
        AgentCapabilityCatalog catalog = catalog(
                List.of(exact, approval, nonSkill), List.of(plain, offline));

        assertThat(lookup.knownSkillCapabilityName(catalog, "skill:exact")).isEqualTo("skill:exact");
        assertThat(lookup.knownSkillCapabilityName(catalog, "exact")).isEqualTo("skill:exact");
        assertThat(lookup.knownSkillCapabilityName(catalog, " id-exact ")).isEqualTo("skill:exact");
        assertThat(lookup.knownSkillCapabilityName(catalog, "alias-name")).isEqualTo("plain-skill");
        assertThat(lookup.knownSkillCapabilityName(catalog, "not-a-skill")).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, "skill:approval")).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, "skill:offline")).isNull();
        assertThat(lookup.knownSkillCapabilityName(catalog, "missing")).isNull();
        assertThat(lookup.knownSkillNames(catalog)).containsExactly("plain-skill", "skill:exact");
    }

    private AgentCapabilityCatalog catalog(AgentCapability... visible) {
        return catalog(List.of(visible), List.of());
    }

    private AgentCapabilityCatalog catalog(
            List<AgentCapability> visible,
            List<AgentCapability> deferrable
    ) {
        return new AgentCapabilityCatalog(
                1L,
                CapabilityProfile.AGENT,
                Instant.EPOCH,
                visible,
                deferrable
        );
    }

    private AgentCapability skill(
            String name,
            boolean requiresApproval,
            CapabilityAvailability availability,
            Map<String, Object> metadata
    ) {
        return capability(name, AgentCapabilityType.SKILL, requiresApproval, availability, metadata);
    }

    private AgentCapability capability(
            String name,
            AgentCapabilityType type,
            boolean requiresApproval,
            CapabilityAvailability availability,
            Map<String, Object> metadata
    ) {
        return new AgentCapability(
                name,
                type,
                "Test capability",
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

