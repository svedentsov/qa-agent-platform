package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;

import java.util.Map;

public record AgentStepPreflightResult(
        QaAgent agent,
        AgentContext context,
        AgentDefinition definition,
        AgentResult blockingResult
) {
    public boolean allowed() {
        return blockingResult == null;
    }

    public static AgentStepPreflightResult allowed(QaAgent agent, AgentContext context) {
        return allowed(agent, context, null);
    }

    public static AgentStepPreflightResult allowed(QaAgent agent, AgentContext context, AgentDefinition definition) {
        return new AgentStepPreflightResult(agent, context, definition, null);
    }

    public static AgentStepPreflightResult rejected(String agentName, String reason) {
        return new AgentStepPreflightResult(null, null, null, AgentResult.failure(agentName, reason));
    }

    public static AgentStepPreflightResult approvalRequired(String agentName, String reason) {
        return new AgentStepPreflightResult(
                null,
                null,
                null,
                AgentResult.pending(agentName, Map.of(
                        "approvalRequired", true,
                        "reason", reason
                ))
        );
    }
}
