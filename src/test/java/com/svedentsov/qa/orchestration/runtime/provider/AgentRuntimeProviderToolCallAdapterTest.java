package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerDecisionDto;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeProviderToolCallAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentRuntimeProviderToolCallAdapter adapter = new AgentRuntimeProviderToolCallAdapter(objectMapper);

    @Test
    void stringifiesNonStringArgumentsThroughRuntimeHelper() throws Exception {
        AgentRuntimePlannerDecisionDto decision = adapter.providerNativeDecision(objectMapper.readTree("""
                {
                  "id": " response-1 ",
                  "tool_calls": [
                    {
                      "id": " call-1 ",
                      "function": {
                        "name": " CALL_AGENT ",
                        "arguments": {
                          "target": 42,
                          "rationale": " use numeric target "
                        }
                      }
                    }
                  ]
                }
                """));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT.name());
        assertThat(decision.target()).isEqualTo("42");
        assertThat(decision.rationale()).isEqualTo("use numeric target");
        assertThat(decision.arguments())
                .containsEntry("providerNativeToolCall", true)
                .containsEntry("providerToolCallId", "call-1")
                .containsEntry("providerResponseId", "response-1");
    }

    @Test
    void resolvesSkillUpdateTargetFromTypedProviderArguments() throws Exception {
        AgentRuntimePlannerDecisionDto decision = adapter.providerNativeDecision(objectMapper.readTree("""
                {
                  "id": "response-2",
                  "output": [
                    {
                      "type": "function_call",
                      "id": "item-2",
                      "call_id": "call-2",
                      "name": "SKILL_UPDATE_PROPOSE",
                      "arguments": "{\\"skillId\\":\\" skill-rag-review \\",\\"rationale\\":\\"   \\"}"
                    }
                  ]
                }
                """));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE.name());
        assertThat(decision.target()).isEqualTo("skill-rag-review");
        assertThat(decision.rationale()).isEqualTo("Нативный вызов инструмента провайдера call-2");
        assertThat(decision.arguments())
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL, true)
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID, "call-2")
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME, "SKILL_UPDATE_PROPOSE")
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID, "response-2")
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID, "item-2");
    }

    @Test
    void redactsProviderNativeToolMetadataBeforeAddingItToDecisionArguments() throws Exception {
        AgentRuntimePlannerDecisionDto decision = adapter.providerNativeDecision(objectMapper.readTree("""
                {
                  "id": "response token=TOKEN_PROVIDER_ADAPTER_RESPONSE",
                  "output": [
                    {
                      "type": "function_call",
                      "id": "item token=TOKEN_PROVIDER_ADAPTER_ITEM",
                      "call_id": "call token=TOKEN_PROVIDER_ADAPTER_CALL",
                      "name": "CALL_AGENT",
                      "arguments": "{\\"target\\":\\"root-cause-analyzer\\",\\"rationale\\":\\"check\\"}"
                    }
                  ]
                }
                """));

        assertThat(decision.arguments().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_PROVIDER_ADAPTER_RESPONSE",
                        "TOKEN_PROVIDER_ADAPTER_ITEM",
                        "TOKEN_PROVIDER_ADAPTER_CALL"
                );
    }
}
