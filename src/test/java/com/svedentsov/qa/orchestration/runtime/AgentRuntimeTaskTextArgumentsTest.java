package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeTaskTextArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTaskTextArgumentsTest {

    @Test
    void taskOrQueryUsesTaskBeforeQueryAndRequestFallback() {
        AgentRuntimeTaskTextArguments arguments = AgentRuntimeTaskTextArguments.from(
                AgentRuntimeDecision.callAgent("custom-qa", Map.of(
                        "task", "  run explicit task  ",
                        "query", "run query"
                ), "custom")
        );

        assertThat(arguments.taskOrQuery("request query", "default task"))
                .isEqualTo("run explicit task");
    }

    @Test
    void taskOrQueryFallsBackToQueryRequestAndDefault() {
        assertThat(AgentRuntimeTaskTextArguments.from(AgentRuntimeDecision.callAgent(
                "custom-qa",
                Map.of("query", "  run query  "),
                "custom"
        )).taskOrQuery("request query", "default task"))
                .isEqualTo("run query");

        assertThat(AgentRuntimeTaskTextArguments.from(AgentRuntimeDecision.callAgent(
                "custom-qa",
                Map.of(),
                "custom"
        )).taskOrQuery("  request query  ", "default task"))
                .isEqualTo("request query");

        assertThat(AgentRuntimeTaskTextArguments.from(null).taskOrQuery(null, "default task"))
                .isEqualTo("default task");
    }

    @Test
    void subtaskTaskOrQueryKeepsDelegationPriority() {
        AgentRuntimeTaskTextArguments arguments = AgentRuntimeTaskTextArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", Map.of(
                        "subtask", "  delegated subtask  ",
                        "task", "delegated task",
                        "query", "delegated query"
                ), "delegate")
        );

        assertThat(arguments.subtaskTaskOrQuery("request query", "default subtask"))
                .isEqualTo("delegated subtask");
    }

    @Test
    void queryOrSubtaskKeepsHeuristicPriority() {
        AgentRuntimeTaskTextArguments arguments = AgentRuntimeTaskTextArguments.from(
                AgentRuntimeDecision.delegateTask("read-only-checklist", Map.of(
                        "subtask", "  background child from subtask  ",
                        "query", "  background child from query  "
                ), "delegate")
        );

        assertThat(arguments.queryOrSubtask("request query"))
                .isEqualTo("background child from query");
    }
}
