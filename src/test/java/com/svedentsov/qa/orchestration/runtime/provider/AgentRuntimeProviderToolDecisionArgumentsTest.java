package com.svedentsov.qa.orchestration.runtime.provider;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderToolDecisionArgumentsTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedValuesAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("agentName", "root-cause-analyzer");
        raw.put("details", nested);

        AgentRuntimeProviderToolDecisionArguments arguments =
                AgentRuntimeProviderToolDecisionArguments.from(raw);

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) arguments.toMap().get("details");
        assertThat(arguments.target(AgentRuntimeDecisionType.CALL_AGENT)).isEqualTo("root-cause-analyzer");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> arguments.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void withProviderMetadataKeepsProviderFieldsInImmutableExport() {
        AgentRuntimeProviderToolDecisionArguments arguments = AgentRuntimeProviderToolDecisionArguments
                .from(Map.of("target", "CALL_RAG"))
                .withProviderMetadata(new AgentRuntimeProviderToolCallMetadata(
                        true,
                        "call-1",
                        "CALL_RAG",
                        "response-1",
                        "item-1"
                ));

        assertThat(arguments.toMap())
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL, true)
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID, "call-1")
                .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME, "CALL_RAG");
        assertThatThrownBy(() -> arguments.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
