package com.svedentsov.qa.agenttesting.agent.skills;

import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;

import java.util.Map;

public abstract class AbstractAiAgentTestingSkill implements AiAgentTestingSkill {

    @SuppressWarnings("unchecked")
    protected <TInput, TOutput> AiAgentTestingTool<TInput, TOutput> tool(
            Map<String, AiAgentTestingTool<?, ?>> tools,
            String toolName
    ) {
        AiAgentTestingTool<?, ?> tool = tools.get(toolName);
        if (tool == null) {
            throw new IllegalStateException("Отсутствует обязательный инструмент: " + toolName);
        }
        return (AiAgentTestingTool<TInput, TOutput>) tool;
    }
}
