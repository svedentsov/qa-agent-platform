package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitDelegationArguments;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeExplicitDelegationArgumentsTest {

    @Test
    void buildsSingleDelegationArgumentsWithOptionalRuntimeHints() {
        Map<String, Object> arguments = new AgentRuntimeExplicitDelegationArguments(
                "run child task",
                5,
                "qa-lead",
                2500,
                true,
                false,
                List.of()
        ).toMap();

        assertThat(arguments)
                .containsEntry("query", "run child task")
                .containsEntry("approvalTtlSeconds", 5)
                .containsEntry("approver", "qa-lead")
                .containsEntry("runtimeHoldMs", 2500)
                .containsEntry("background", true)
                .containsEntry("resultReentry", true)
                .containsEntry("explicitDelegation", true)
                .containsEntry("subtask", "run child task")
                .doesNotContainKeys("parallel", "targets");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void buildsParallelDelegationArgumentsWithTargets() {
        Map<String, Object> arguments = new AgentRuntimeExplicitDelegationArguments(
                "compare child outputs",
                null,
                null,
                null,
                false,
                true,
                List.of("read-only-checklist", "root-cause-analyzer")
        ).toMap();

        assertThat(arguments)
                .containsEntry("query", "compare child outputs")
                .containsEntry("subtask", "compare child outputs")
                .containsEntry("explicitDelegation", true)
                .containsEntry("parallel", true)
                .containsEntry("targets", List.of("read-only-checklist", "root-cause-analyzer"))
                .doesNotContainKeys("approvalTtlSeconds", "approver", "runtimeHoldMs", "background", "resultReentry");
        assertThatThrownBy(() -> arguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> targets(arguments).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private List<Object> targets(Map<String, Object> arguments) {
        return (List<Object>) arguments.get("targets");
    }
}
