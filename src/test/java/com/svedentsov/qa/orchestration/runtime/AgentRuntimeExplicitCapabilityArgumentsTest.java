package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitCapabilityArguments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeExplicitCapabilityArgumentsTest {

    @Test
    void buildsQueryOnlyArguments() {
        Map<String, Object> arguments = new AgentRuntimeExplicitCapabilityArguments(
                "run selected capability",
                null,
                null,
                null,
                false
        ).toMap();

        assertThat(arguments)
                .containsEntry("query", "run selected capability")
                .doesNotContainKeys("approvalTtlSeconds", "approver", "runtimeHoldMs", "background", "resultReentry");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void includesOptionalRuntimeHintsAndBackgroundFlags() {
        Map<String, Object> arguments = new AgentRuntimeExplicitCapabilityArguments(
                "run selected capability",
                7,
                "qa-lead",
                2500,
                true
        ).toMap();

        assertThat(arguments)
                .containsEntry("query", "run selected capability")
                .containsEntry("approvalTtlSeconds", 7)
                .containsEntry("approver", "qa-lead")
                .containsEntry("runtimeHoldMs", 2500)
                .containsEntry("background", true)
                .containsEntry("resultReentry", true);
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
