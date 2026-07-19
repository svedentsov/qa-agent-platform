package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityInputSchema;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilitySchemaBeforeExecuteTest {

    @Test
    void everyExecutableGoldenCapabilityLoadsExactSchemaBeforeExecution() {
        List<AgentCapability> capabilities = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            capabilities.add(capability("worker-" + index, CapabilityAvailability.available(), index));
        }
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                7,
                CapabilityProfile.AGENT,
                Instant.EPOCH,
                List.of(),
                capabilities
        );

        int loaded = 0;
        for (int index = 0; index < capabilities.size(); index++) {
            AgentRuntimeExecutableCapabilityResolver.Resolution resolution =
                    AgentRuntimeExecutableCapabilityResolver.agentResolution(catalog, "worker-" + index);
            if (resolution.executable()
                    && resolution.inputSchema() != null
                    && Boolean.TRUE.equals(resolution.inputSchema().traceSummary().get("schemaLoadedBeforeExecute"))) {
                loaded++;
            }
            assertThat(resolution.inputSchema().requiredFields()).containsExactly("projectId", "query" + index);
            assertThat(resolution.inputSchema().schema()).containsEntry("type", "object");
            assertThat(resolution.inputSchema().fingerprint()).hasSize(64);
        }

        assertThat(loaded).isEqualTo(capabilities.size());
    }

    @Test
    void schemaFingerprintIsStableAcrossMapPermutationAndUnavailableResolutionIsTyped() {
        Map<String, Object> propertiesFirst = new LinkedHashMap<>();
        propertiesFirst.put("query", Map.of("type", "string"));
        propertiesFirst.put("projectId", Map.of("type", "string", "format", "uuid"));
        Map<String, Object> propertiesSecond = new LinkedHashMap<>();
        propertiesSecond.put("projectId", Map.of("format", "uuid", "type", "string"));
        propertiesSecond.put("query", Map.of("type", "string"));
        AgentCapability first = schemaCapability("schema-worker", propertiesFirst);
        AgentCapability second = schemaCapability("schema-worker", propertiesSecond);

        assertThat(AgentCapabilityInputSchema.from(second).fingerprint())
                .isEqualTo(AgentCapabilityInputSchema.from(first).fingerprint());

        AgentCapability unavailable = capability(
                "offline-worker",
                CapabilityAvailability.requiresConfiguration("jira", "missing"),
                1
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.EPOCH,
                List.of(unavailable),
                List.of()
        );
        AgentRuntimeExecutableCapabilityResolver.Resolution resolution =
                AgentRuntimeExecutableCapabilityResolver.agentResolution(catalog, "offline-worker");

        assertThat(resolution.executable()).isFalse();
        assertThat(resolution.inputSchema()).isNull();
        assertThat(resolution.failureDetails())
                .containsEntry("failureCode", "CAPABILITY_REQUIRES_CONFIGURATION")
                .containsEntry("schemaLoadedBeforeExecute", false)
                .containsEntry("requiredIntegration", "jira");
    }

    private AgentCapability capability(String name, CapabilityAvailability availability, int index) {
        Map<String, Object> inputSchema = new LinkedHashMap<>();
        inputSchema.put("type", "object");
        inputSchema.put("properties", Map.of(
                "projectId", Map.of("type", "string"),
                "query" + index, Map.of("type", "string")
        ));
        inputSchema.put("required", List.of("projectId", "query" + index));
        return new AgentCapability(
                name,
                AgentCapabilityType.TOOL_AGENT,
                "Worker " + index,
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                availability,
                Map.of("contract", Map.of("inputSchema", inputSchema)),
                List.of("worker")
        );
    }

    private AgentCapability schemaCapability(String name, Map<String, Object> properties) {
        Map<String, Object> inputSchema = new LinkedHashMap<>();
        inputSchema.put("type", "object");
        inputSchema.put("properties", properties);
        inputSchema.put("required", List.of("projectId", "query"));
        return new AgentCapability(
                name,
                AgentCapabilityType.TOOL_AGENT,
                "Schema worker",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of("contract", Map.of("inputSchema", inputSchema)),
                List.of("worker")
        );
    }
}
