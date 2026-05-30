package com.svedentsov.qa.agenttesting.agent.execution;

import java.util.List;

public record AiAgentTestingExecutionPlan(
        AiAgentTestingExecutionMode mode,
        List<String> skillNames,
        boolean failFast
) {

    public AiAgentTestingExecutionPlan {
        mode = mode == null ? AiAgentTestingExecutionMode.ADAPTIVE : mode;
        skillNames = skillNames == null ? List.of() : List.copyOf(skillNames);
    }
}
