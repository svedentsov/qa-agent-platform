package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionRepairServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentRuntimeDecisionRepairService service = new AgentRuntimeDecisionRepairService(
            objectMapper,
            new JsonExtractorUtil(objectMapper),
            new AgentRuntimePlannerDecisionMapper(new AgentRuntimePlannerCapabilityLookup())
    );

    @Test
    void parsesRegularPlannerJsonDecision() {
        AgentRuntimeDecision decision = service.parseDecision("""
                {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"best match"}
                """, state(catalog(agent("root-cause-analyzer"))));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments()).containsEntry("query", "Find RCA");
    }

    @Test
    void parsesProviderNativeToolCallDecision() {
        AgentRuntimeDecision decision = service.parseDecision("""
                {
                  "id": "response-1",
                  "tool_calls": [
                    {
                      "id": "call-1",
                      "function": {
                        "name": "CALL_AGENT",
                        "arguments": "{\\"target\\":\\"root-cause-analyzer\\",\\"query\\":\\"Find RCA\\"}"
                      }
                    }
                  ]
                }
                """, state(catalog(agent("root-cause-analyzer"))));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments())
                .containsEntry("query", "Find RCA")
                .containsEntry("providerNativeToolCall", true)
                .containsEntry("providerToolCallId", "call-1");
    }

    @Test
    void returnsRepairSignalForContentPolicyBlock() {
        assertThatThrownBy(() -> service.parseDecision(
                "The request was blocked by policy due to content policy restrictions.",
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "CONTENT_POLICY_BLOCK")
                                .containsEntry("deterministicFailure", true)
                                .containsEntry("repairable", true));
    }

    @Test
    void returnsRepairSignalForMalformedPlannerJson() {
        assertThatThrownBy(() -> service.parseDecision(
                "this is not a planner decision",
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair -> {
                    assertThat(repair.observation().summary()).contains("некорректное JSON-решение");
                    assertThat(repair.observation().details()).containsEntry("repairable", true);
                });
    }

    @Test
    void repairDetailsUseRuntimeMapContract() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("repairCode", "TEST_REPAIR");
        details.put("nullable", null);
        details.put(null, "dropped");

        AgentRuntimePlannerRepairException repair = new AgentRuntimePlannerRepairException("repair", details);

        assertThat(repair.observation().details())
                .containsEntry("repairCode", "TEST_REPAIR")
                .containsEntry("repairable", true)
                .doesNotContainKey("nullable")
                .doesNotContainKey(null);
        assertThatThrownBy(() -> repair.observation().details().put("changed", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        UniversalRequest request = new UniversalRequest(
                "Build regression tests",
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

    private AgentCapabilityCatalog catalog(AgentCapability... capabilities) {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(capabilities),
                List.of()
        );
    }

    private AgentCapability agent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }
}
