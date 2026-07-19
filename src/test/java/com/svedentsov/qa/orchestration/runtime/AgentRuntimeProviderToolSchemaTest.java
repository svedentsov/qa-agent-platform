package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.AgentToolsetRuntimeSnapshot;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolSchema;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderToolSchemaTest {

    @Test
    @SuppressWarnings("unchecked")
    void exportsProviderToolDefinitionsWithTargetEnumsAndRequiredFields() {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                11,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(
                        capability("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, true),
                        capability("jira-ticket-creator", AgentCapabilityType.TOOL_AGENT, false),
                        capability("release-readiness-pipeline", AgentCapabilityType.PIPELINE, true),
                        capability("skill:api-e2e", AgentCapabilityType.SKILL, true)
                ),
                List.of()
        );

        List<Map<String, Object>> definitions = AgentRuntimeProviderToolSchema.definitions(catalog);

        assertThat(definitions).hasSize(AgentRuntimeDecisionType.values().length);
        Map<String, Object> finalAnswer = toolByName(definitions, "FINAL_ANSWER");
        Map<String, Object> callAgentTarget = targetSchema(toolByName(definitions, "CALL_AGENT"));
        Map<String, Object> pipelineTarget = targetSchema(toolByName(definitions, "CALL_PIPELINE"));
        Map<String, Object> skillTarget = targetSchema(toolByName(definitions, "SKILL_VIEW"));
        Map<String, Object> sourceSearch = toolByName(definitions, "source_search");

        assertThat(required(finalAnswer)).containsExactly("answer", "usedEvidenceIds");
        Map<String, Object> evidenceIds = propertySchema(finalAnswer, "usedEvidenceIds");
        assertThat(evidenceIds)
                .containsEntry("type", "array")
                .containsEntry("uniqueItems", true);
        assertThat((Map<String, Object>) evidenceIds.get("items"))
                .containsEntry("type", "string")
                .containsEntry("format", "uuid");
        assertThat((List<String>) callAgentTarget.get("enum"))
                .containsExactly("root-cause-analyzer")
                .doesNotContain("jira-ticket-creator");
        assertThat((String) callAgentTarget.get("description"))
                .contains("toolsetFingerprint=" + catalog.toolsetFingerprint());
        assertThat((List<String>) pipelineTarget.get("enum"))
                .containsExactly("release-readiness-pipeline");
        assertThat((List<String>) skillTarget.get("enum"))
                .containsExactly("skill:api-e2e");
        assertThat(required(sourceSearch))
                .containsExactly("query", "limit", "maxBytes", "maxTokens");
        assertThat((Map<String, Object>) sourceSearch.get("parameters"))
                .containsEntry("additionalProperties", false);
        assertThat(propertySchema(sourceSearch, "versionId"))
                .containsEntry("type", "string")
                .containsEntry("format", "uuid");
    }

    @Test
    void keepsOptionalTargetSchemaForNonTargetDecisionWithoutCatalog() {
        Map<String, Object> capabilitySearchTarget = targetSchema(toolByName(
                AgentRuntimeProviderToolSchema.definitions(null),
                "CAPABILITY_SEARCH"
        ));

        assertThat(capabilitySearchTarget)
                .containsEntry("type", "string")
                .containsKey("description")
                .doesNotContainKey("enum");
    }

    @Test
    @SuppressWarnings("unchecked")
    void exportsDeepImmutableProviderToolDefinitions() {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                12,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(capability("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, true)),
                List.of()
        );

        List<Map<String, Object>> definitions = AgentRuntimeProviderToolSchema.definitions(catalog);
        Map<String, Object> callAgent = toolByName(definitions, "CALL_AGENT");
        Map<String, Object> parameters = (Map<String, Object>) callAgent.get("parameters");
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        Map<String, Object> query = (Map<String, Object>) properties.get("query");
        Map<String, Object> target = (Map<String, Object>) properties.get("target");
        List<String> targetEnum = (List<String>) target.get("enum");

        assertThatThrownBy(() -> definitions.add(Map.of("name", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> callAgent.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> parameters.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> properties.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> query.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> targetEnum.add("late-capability"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void filtersProviderToolDefinitionsByRuntimeModeDecisionPolicy() {
        AgentRuntimeModeSpec architectMode = new AgentRuntimeModeRegistry()
                .required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentCapabilityCatalog catalog = catalogWithMode(
                architectMode,
                List.of(
                        capability("architecture-review-synthesizer", AgentCapabilityType.SYSTEM_AGENT, true),
                        capability("developer-pipeline", AgentCapabilityType.PIPELINE, true)
                ),
                List.of()
        );

        List<Map<String, Object>> definitions = AgentRuntimeProviderToolSchema.definitions(catalog);

        assertThat(definitions).extracting(tool -> tool.get("name"))
                .contains("FINAL_ANSWER", "CALL_AGENT", "DELEGATE_TASK", "CONTROLLED_STOP")
                .doesNotContain("CALL_PIPELINE");
        assertThat((String) toolByName(definitions, "CALL_AGENT").get("description"))
                .contains("runtimeMode=" + AgentRuntimeModeRegistry.ARCHITECT_PLAN);
    }

    @Test
    void recordsSchemaTargetMetricsForExposedAndHiddenModeDecisions() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AgentRuntimeModeSpec architectMode = new AgentRuntimeModeRegistry()
                .required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentCapabilityCatalog catalog = catalogWithMode(
                architectMode,
                List.of(capability("architecture-review-synthesizer", AgentCapabilityType.SYSTEM_AGENT, true)),
                List.of()
        );

        AgentRuntimeProviderToolSchema.definitions(catalog, new AgentRuntimeModeMetrics(meterRegistry));

        assertThat(meterRegistry.get("agent_runtime_mode_schema_targets")
                .tag("mode", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .tag("decision", AgentRuntimeDecisionType.CALL_AGENT.name())
                .tag("status", "exposed")
                .counter()
                .count()).isEqualTo(1.0);
        assertThat(meterRegistry.get("agent_runtime_mode_schema_targets")
                .tag("mode", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .tag("decision", AgentRuntimeDecisionType.CALL_PIPELINE.name())
                .tag("status", "hidden")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> targetSchema(Map<String, Object> tool) {
        Map<String, Object> parameters = (Map<String, Object>) tool.get("parameters");
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        return (Map<String, Object>) properties.get("target");
    }

    @SuppressWarnings("unchecked")
    private List<String> required(Map<String, Object> tool) {
        Map<String, Object> parameters = (Map<String, Object>) tool.get("parameters");
        return (List<String>) parameters.get("required");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> propertySchema(Map<String, Object> tool, String property) {
        Map<String, Object> parameters = (Map<String, Object>) tool.get("parameters");
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        return (Map<String, Object>) properties.get(property);
    }

    private Map<String, Object> toolByName(List<Map<String, Object>> tools, String name) {
        return tools.stream()
                .filter(tool -> name.equals(tool.get("name")))
                .findFirst()
                .orElseThrow();
    }

    private AgentCapability capability(String name, AgentCapabilityType type, boolean available) {
        return new AgentCapability(
                name,
                type,
                "Тестовая возможность",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                available ? CapabilityAvailability.available() : CapabilityAvailability.unavailable("disabled"),
                Map.of(),
                List.of("test")
        );
    }

    private AgentCapabilityCatalog catalogWithMode(
            AgentRuntimeModeSpec mode,
            List<AgentCapability> visible,
            List<AgentCapability> deferrable
    ) {
        AgentCapabilityCatalogRequest request = new AgentCapabilityCatalogRequest(
                mode.compatibilityProfile(),
                null,
                List.of(),
                mode
        );
        AgentToolsetRuntimeSnapshot snapshot = AgentToolsetRuntimeSnapshot.from(
                42,
                mode.compatibilityProfile(),
                request,
                visible,
                deferrable,
                0
        );
        return new AgentCapabilityCatalog(
                42,
                mode.compatibilityProfile(),
                Instant.now(),
                visible,
                deferrable,
                snapshot,
                mode
        );
    }
}
