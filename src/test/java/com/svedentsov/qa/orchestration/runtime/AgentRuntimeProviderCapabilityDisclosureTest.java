package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityDiscovery;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolSchema;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeProviderCapabilityDisclosureTest {

    @Test
    @SuppressWarnings("unchecked")
    void nativeToolTargetsUseTheSameBudgetedDisclosureAsJsonPlanner() {
        AgentRuntimeState state = state();
        AgentCapabilityDiscovery.Disclosure disclosure = AgentCapabilityDiscovery.disclose(state);

        List<Map<String, Object>> definitions = AgentRuntimeProviderToolSchema.definitions(
                state,
                AgentRuntimeModeMetrics.noop()
        );
        Map<String, Object> callAgent = definitions.stream()
                .filter(tool -> "CALL_AGENT".equals(tool.get("name")))
                .findFirst()
                .orElseThrow();
        Map<String, Object> parameters = (Map<String, Object>) callAgent.get("parameters");
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        Map<String, Object> target = (Map<String, Object>) properties.get("target");
        List<String> nativeTargets = (List<String>) target.get("enum");
        List<String> disclosedAgentTargets = disclosure.namesForTypes(Set.of(
                AgentCapabilityType.SYSTEM_AGENT,
                AgentCapabilityType.TOOL_AGENT,
                AgentCapabilityType.CUSTOM_AGENT
        ));

        assertThat(nativeTargets).containsExactlyElementsOf(disclosedAgentTargets);
        assertThat(nativeTargets).contains("zero-trust-policy-auditor");
        assertThat(nativeTargets).doesNotContain("forbidden-zero-trust-admin");
        assertThat(disclosure.toPromptMap())
                .containsEntry("budgetBytes", AgentCapabilityDiscovery.PROMPT_METADATA_BUDGET_BYTES)
                .containsEntry("schemaLoadRequiredBeforeExecute", true)
                .containsEntry("fullSchemasIncluded", false);
    }

    private AgentRuntimeState state() {
        List<AgentCapability> deferrable = new ArrayList<>();
        deferrable.add(capability(
                "zero-trust-policy-auditor",
                "Audits zero trust and least privilege policies",
                CapabilityAvailability.available()
        ));
        deferrable.add(capability(
                "forbidden-zero-trust-admin",
                "Audits zero trust admin policy",
                CapabilityAvailability.forbidden("admin scope")
        ));
        for (int index = 0; index < 100; index++) {
            deferrable.add(capability(
                    "decoy-agent-" + index,
                    "Generic helper agent " + index,
                    CapabilityAvailability.available()
            ));
        }
        AgentCapability coreSearch = new AgentCapability(
                "CAPABILITY_SEARCH",
                AgentCapabilityType.RUNTIME_ACTION,
                "Search capabilities",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("domain", "runtime"),
                List.of("core")
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.EPOCH,
                List.of(coreSearch),
                deferrable
        );
        UniversalRequest request = new UniversalRequest(
                "audit zero trust least privilege policy",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog,
                List.of(),
                0
        );
    }

    private AgentCapability capability(
            String name,
            String description,
            CapabilityAvailability availability
    ) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                description,
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                availability,
                Map.of("domain", "security", "scope", "project"),
                List.of("security", "audit")
        );
    }
}
