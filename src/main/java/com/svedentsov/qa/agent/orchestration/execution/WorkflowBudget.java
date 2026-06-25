package com.svedentsov.qa.agent.orchestration.execution;

public record WorkflowBudget(
        boolean enabled,
        int maxSteps,
        int maxAgentCalls,
        long maxDurationMs
) {
    static WorkflowBudget disabled() {
        return new WorkflowBudget(false, Integer.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE);
    }

    static WorkflowBudget agentModeDefault() {
        return new WorkflowBudget(true, 5, 5, 120_000);
    }
}
