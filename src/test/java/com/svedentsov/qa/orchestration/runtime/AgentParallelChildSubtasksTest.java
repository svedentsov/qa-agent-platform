package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentParallelChildSubtasksTest {

    @Test
    void prefersTargetSpecificSubtaskOverIndexSpecificSubtask() {
        AgentParallelChildSubtasks subtasks = AgentParallelChildSubtasks.from(
                AgentRuntimeDecision.delegateTask("parent-agent", Map.of(
                        "subtasks", Map.of(
                                "beta", "Target-specific checklist",
                                "1", "Index-specific checklist"
                        )
                ), "parallel")
        );

        assertThat(subtasks.childSubtask("beta", 1)).isEqualTo("Target-specific checklist");
    }

    @Test
    void readsIndexedListSubtask() {
        AgentParallelChildSubtasks subtasks = AgentParallelChildSubtasks.from(
                AgentRuntimeDecision.delegateTask("parent-agent", Map.of(
                        "subtasks", List.of("First checklist", "Second checklist")
                ), "parallel")
        );

        assertThat(subtasks.childSubtask("beta", 1)).isEqualTo("Second checklist");
        assertThat(subtasks.childSubtask("gamma", 3)).isNull();
    }
}
