package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolContinuation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderToolContinuationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void buildsContinuationFromLatestProviderObservation() throws Exception {
        AgentRuntimeObservation oldObservation = observation(
                "root-cause-analyzer",
                Map.of(
                        "providerResponseId", "resp_old",
                        "providerToolCallId", "call_old"
                ),
                "Old summary",
                "Old message",
                "Old planner content"
        );
        AgentRuntimeObservation skippedObservation = observation(
                "test-quality-gate",
                Map.of("providerResponseId", "resp_without_call"),
                "Skipped summary",
                "Skipped message",
                "Skipped planner content"
        );
        AgentRuntimeObservation latestObservation = observation(
                "root-cause-analyzer",
                Map.of(
                        "providerResponseId", "resp_new",
                        "providerToolCallId", "call_new"
                ),
                "New summary",
                "New message",
                "New planner content"
        );

        AgentRuntimeProviderToolContinuation continuation = AgentRuntimeProviderToolContinuation
                .from(state(oldObservation, skippedObservation, latestObservation), objectMapper)
                .orElseThrow();

        assertThat(continuation.previousResponseId()).isEqualTo("resp_new");
        assertThat(continuation.inputItems()).hasSize(1);
        Map<String, Object> inputItem = continuation.inputItems().get(0);
        assertThat(inputItem)
                .containsEntry("type", "function_call_output")
                .containsEntry("call_id", "call_new");
        assertThat(jsonOutput(inputItem))
                .containsEntry("capabilityName", "root-cause-analyzer")
                .containsEntry("status", "SUCCESS")
                .containsEntry("summary", "New summary")
                .containsEntry("content", "New planner content");
    }

    @Test
    void returnsEmptyWhenProviderMetadataIsMissing() {
        AgentRuntimeObservation observation = observation(
                "root-cause-analyzer",
                Map.of("providerResponseId", "resp_without_call"),
                "Summary",
                "Message",
                "Planner content"
        );

        assertThat(AgentRuntimeProviderToolContinuation.from(state(observation), objectMapper)).isEmpty();
        assertThat(AgentRuntimeProviderToolContinuation.from(null, objectMapper)).isEmpty();
    }

    @Test
    void abbreviatesLongProviderOutput() throws Exception {
        String longContent = "x".repeat(16_050);
        AgentRuntimeObservation observation = observation(
                "root-cause-analyzer",
                Map.of(
                        "providerResponseId", "resp_long",
                        "providerToolCallId", "call_long"
                ),
                "Long summary",
                "Long message",
                longContent
        );

        AgentRuntimeProviderToolContinuation continuation = AgentRuntimeProviderToolContinuation
                .from(state(observation), objectMapper)
                .orElseThrow();

        String content = (String) jsonOutput(continuation.inputItems().get(0)).get("content");
        assertThat(content)
                .hasSize(16_003)
                .endsWith("...");
    }

    @Test
    void exposesImmutableInputItems() {
        AgentRuntimeProviderToolContinuation continuation = new AgentRuntimeProviderToolContinuation(
                "resp_immutable",
                List.of(Map.of("type", "function_call_output"))
        );

        assertThatThrownBy(() -> continuation.inputItems().add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> continuation.inputItems().get(0).put("call_id", "call_immutable"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedInputItemsAndExportsDeepImmutableItems() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "function_call_output");
        item.put("metadata", nested);

        AgentRuntimeProviderToolContinuation continuation = new AgentRuntimeProviderToolContinuation(
                "resp_nested",
                List.of(item)
        );

        nested.put("status", "измененный");
        Map<String, Object> metadata = (Map<String, Object>) continuation.inputItems().get(0).get("metadata");
        assertThat(metadata).containsEntry("status", "исходный");
        assertThatThrownBy(() -> metadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private Map<String, Object> jsonOutput(Map<String, Object> inputItem) throws Exception {
        return objectMapper.readValue((String) inputItem.get("output"), new TypeReference<>() {
        });
    }

    private AgentRuntimeObservation observation(
            String capabilityName,
            Map<String, Object> details,
            String summary,
            String messageContent,
            String plannerMessageContent
    ) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.SUCCESS,
                summary,
                details,
                "tool",
                capabilityName,
                messageContent,
                plannerMessageContent
        );
    }

    private AgentRuntimeState state(AgentRuntimeObservation... observations) {
        return new AgentRuntimeState(null, null, null, List.of(observations), observations.length);
    }
}
