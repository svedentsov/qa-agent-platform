package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolArguments;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeProviderToolArgumentsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesTextualJsonArgumentsAsImmutableMap() throws Exception {
        Map<String, Object> arguments = AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("\"{\\\"target\\\":\\\"root-cause-analyzer\\\",\\\"query\\\":\\\"Find RCA\\\"}\""),
                "call-1",
                "CALL_AGENT"
        );

        assertThat(arguments)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("query", "Find RCA");
        assertThatThrownBy(() -> arguments.put("providerNativeToolCall", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void parsesObjectArgumentsAndKeepsNestedPayload() throws Exception {
        Map<String, Object> arguments = AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("""
                        {"target":"root-cause-analyzer","options":{"priority":"high","tags":["runtime"]}}
                        """),
                "call-2",
                "CALL_AGENT"
        );

        assertThat(arguments).containsEntry("target", "root-cause-analyzer");
        assertThat(arguments.get("options")).isInstanceOf(Map.class);
        Map<String, Object> options = (Map<String, Object>) arguments.get("options");
        assertThat(options.get("priority")).isEqualTo("high");
        assertThat(options.get("tags")).isInstanceOf(List.class);
        assertThat(((List<String>) options.get("tags"))).containsExactly("runtime");
        assertThatThrownBy(() -> options.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) options.get("tags")).add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void returnsEmptyImmutableMapForBlankOrMissingArguments() throws Exception {
        Map<String, Object> blank = AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("\"  \""),
                "call-3",
                "CALL_AGENT"
        );
        Map<String, Object> missing = AgentRuntimeProviderToolArguments.from(objectMapper, null, "call-4", "CALL_AGENT");

        assertThat(blank).isEmpty();
        assertThat(missing).isEmpty();
        assertThatThrownBy(() -> blank.put("providerToolCallId", "call-3"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> missing.put("providerToolCallId", "call-4"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void throwsRepairSignalForMalformedTextualArguments() throws Exception {
        assertThatThrownBy(() -> AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("\"{bad-json\""),
                "call-5",
                "CALL_AGENT"
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_INVALID")
                                .containsEntry("providerToolCallId", "call-5")
                                .containsEntry("providerToolName", "CALL_AGENT")
                                .containsEntry("argumentsRedacted", true));
    }

    @Test
    void throwsRepairSignalForNonObjectArguments() throws Exception {
        assertThatThrownBy(() -> AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("[\"not-object\"]"),
                "call-6",
                "CALL_AGENT"
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED")
                                .containsEntry("providerToolCallId", "call-6")
                                .containsEntry("argumentNodeType", "ARRAY"));
    }

    @Test
    void throwsRepairSignalForTextualJsonThatIsNotObject() throws Exception {
        assertThatThrownBy(() -> AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("\"[\\\"not-object\\\"]\""),
                "call-7",
                "CALL_AGENT"
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED")
                                .containsEntry("providerToolCallId", "call-7")
                                .containsEntry("argumentNodeType", "ARRAY"));
    }

    @Test
    void throwsRepairSignalForTextualJsonNullArguments() throws Exception {
        assertThatThrownBy(() -> AgentRuntimeProviderToolArguments.from(
                objectMapper,
                objectMapper.readTree("\"null\""),
                "call-8",
                "CALL_AGENT"
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED")
                                .containsEntry("providerToolCallId", "call-8")
                                .containsEntry("argumentNodeType", "NULL"));
    }
}
