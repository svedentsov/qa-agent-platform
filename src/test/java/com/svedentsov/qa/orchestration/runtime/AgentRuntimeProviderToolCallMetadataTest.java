package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderToolCallMetadataTest {

    @Test
    void exportsProviderToolCallMetadataInStableOrder() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                Map.of(
                        "providerNativeToolCall", true,
                        "providerToolCallId", "call-1",
                        "providerToolName", "CALL_AGENT",
                        "providerResponseId", "resp-1",
                        "providerResponseItemId", "item-1"
                ),
                "native tool call"
        );

        assertThat(AgentRuntimeProviderToolCallMetadata.from(decision).toMap())
                .containsExactly(
                        Map.entry("providerNativeToolCall", true),
                        Map.entry("providerToolCallId", "call-1"),
                        Map.entry("providerToolName", "CALL_AGENT"),
                        Map.entry("providerResponseId", "resp-1"),
                        Map.entry("providerResponseItemId", "item-1")
                );
    }

    @Test
    void omitsMissingBlankAndFalseMetadata() {
        Map<String, Object> rawArguments = new LinkedHashMap<>();
        rawArguments.put("providerNativeToolCall", false);
        rawArguments.put("providerToolCallId", " ");
        rawArguments.put("providerToolName", null);
        rawArguments.put("providerResponseId", "");
        rawArguments.put("providerResponseItemId", "item-1");
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                rawArguments,
                "partial metadata"
        );

        assertThat(AgentRuntimeProviderToolCallMetadata.from(decision).toMap())
                .containsExactly(Map.entry("providerResponseItemId", "item-1"));
    }

    @Test
    void emptyDecisionExportsEmptyMetadata() {
        assertThat(AgentRuntimeProviderToolCallMetadata.from(null).toMap()).isEmpty();
    }

    @Test
    void redactsProviderToolMetadataBeforeExportingMap() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                Map.of(
                        "providerNativeToolCall", true,
                        "providerToolCallId", "call token=TOKEN_PROVIDER_TOOL_CALL",
                        "providerToolName", "CALL_AGENT token=TOKEN_PROVIDER_TOOL_NAME",
                        "providerResponseId", "resp token=TOKEN_PROVIDER_RESPONSE",
                        "providerResponseItemId", "item token=TOKEN_PROVIDER_ITEM"
                ),
                "native tool call"
        );

        assertThat(AgentRuntimeProviderToolCallMetadata.from(decision).toMap().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_PROVIDER_TOOL_CALL",
                        "TOKEN_PROVIDER_TOOL_NAME",
                        "TOKEN_PROVIDER_RESPONSE",
                        "TOKEN_PROVIDER_ITEM"
                );
    }

    @Test
    void exportsImmutableProviderToolMetadataMap() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                Map.of("providerToolCallId", "call-1"),
                "native tool call"
        );

        assertThatThrownBy(() -> AgentRuntimeProviderToolCallMetadata.from(decision).toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
