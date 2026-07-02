package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalContextPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void readsRuntimeApprovalContextAndPreservesNullableLegacyValues() throws Exception {
        PendingApproval approval = PendingApproval.builder()
                .context("""
                        {
                          "source": "agent-runtime",
                          "approvalScope": null,
                          "approvalProvenance": {
                            "requestedActionId": "action-1",
                            "sourceSurface": null
                          }
                        }
                        """)
                .build();

        AgentRuntimeApprovalContextPayload payload = AgentRuntimeApprovalContextPayload.parse(approval, objectMapper);

        assertThat(payload.agentRuntimeSource()).isTrue();
        assertThat(payload.values()).containsKey("approvalScope");
        assertThat(payload.values().get("approvalScope")).isNull();
        assertThat(payload.mapValue("approvalProvenance"))
                .containsEntry("requestedActionId", "action-1")
                .containsKey("sourceSurface");
        assertThat(payload.mapValue("approvalProvenance").get("sourceSurface")).isNull();
    }

    @Test
    void returnsEmptyPayloadForBlankOrMalformedLenientContext() {
        assertThat(AgentRuntimeApprovalContextPayload.lenient(PendingApproval.builder().context(" ").build()).values())
                .isEmpty();
        assertThat(AgentRuntimeApprovalContextPayload.lenient(PendingApproval.builder().context("{bad-json").build()).values())
                .isEmpty();
        assertThat(AgentRuntimeApprovalContextPayload.lenient(PendingApproval.builder().context("[\"not-object\"]").build()).values())
                .isEmpty();
    }

    @Test
    void strictParseThrowsForMalformedContext() {
        PendingApproval approval = PendingApproval.builder()
                .context("{bad-json")
                .build();

        assertThatThrownBy(() -> AgentRuntimeApprovalContextPayload.parse(approval, objectMapper))
                .isInstanceOf(JsonProcessingException.class);
    }

    @Test
    void strictParseThrowsForNonObjectContext() {
        PendingApproval approval = PendingApproval.builder()
                .context("[\"not-object\"]")
                .build();

        assertThatThrownBy(() -> AgentRuntimeApprovalContextPayload.parse(approval, objectMapper))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Полезная нагрузка JSON должна быть объектом");
    }

    @Test
    void mapValueNormalizesNonStringKeysAndReturnsImmutableMap() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(null, "hidden");
        nested.put(42, "answer");
        nested.put("nullable", null);
        AgentRuntimeApprovalContextPayload payload = new AgentRuntimeApprovalContextPayload(Map.of("nested", nested));

        Map<String, Object> normalized = payload.mapValue("nested");

        assertThat(normalized)
                .containsEntry("42", "answer")
                .containsKey("nullable");
        assertThat(normalized.get("nullable")).isNull();
        assertThat(normalized.containsKey(null)).isFalse();
        assertThatThrownBy(() -> normalized.put("new", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsNestedContextValuesAndReturnsImmutableNestedMapValue() {
        Map<Object, Object> nested = new LinkedHashMap<>();
        nested.put(42, "initial");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("nested", nested);

        AgentRuntimeApprovalContextPayload payload = new AgentRuntimeApprovalContextPayload(values);
        nested.put(42, "mutated");

        Map<String, Object> normalized = payload.mapValue("nested");

        assertThat(normalized).containsEntry("42", "initial");
        assertThatThrownBy(() -> payload.values().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> normalized.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
