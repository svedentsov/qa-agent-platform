package com.svedentsov.qa.aiagenttesting.agent.skills;

import com.svedentsov.qa.aiagenttesting.agent.tools.AiAgentTestingTool;

import java.util.Map;

public abstract class AbstractAiAgentTestingSkill implements AiAgentTestingSkill {

    @SuppressWarnings("unchecked")
    protected <TInput, TOutput> AiAgentTestingTool<TInput, TOutput> tool(
            Map<String, AiAgentTestingTool<?, ?>> tools,
            String toolName
    ) {
        AiAgentTestingTool<?, ?> tool = tools.get(toolName);
        if (tool == null) {
            throw new IllegalStateException("Required tool is missing: " + toolName);
        }
        return (AiAgentTestingTool<TInput, TOutput>) tool;
    }
}
