package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionContextDetailsTest {

    @Test
    void exportsDecisionContextDetailsInStableOrder() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                Map.of(
                        "providerNativeToolCall", true,
                        "providerToolCallId", "call-planner-1",
                        "providerToolName", "CALL_AGENT",
                        "providerResponseId", "resp-planner-1",
                        "providerResponseItemId", "item-planner-1"
                ),
                "native provider call"
        );

        Map<String, Object> details = AgentRuntimeDecisionContextDetails.from(decision).toMap();

        assertThat(details)
                .containsExactly(
                        Map.entry("type", "CALL_AGENT"),
                        Map.entry("target", "root-cause-analyzer"),
                        Map.entry("rationale", "native provider call"),
                        Map.entry("providerNativeToolCall", true),
                        Map.entry("providerToolCallId", "call-planner-1"),
                        Map.entry("providerToolName", "CALL_AGENT"),
                        Map.entry("providerResponseId", "resp-planner-1"),
                        Map.entry("providerResponseItemId", "item-planner-1")
                );
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void omitsMissingTargetAndProviderMetadata() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer("Готово.");

        assertThat(AgentRuntimeDecisionContextDetails.from(decision).toMap())
                .containsExactly(
                        Map.entry("type", "FINAL_ANSWER"),
                        Map.entry("rationale", "Финальный ответ")
                );
    }
}
