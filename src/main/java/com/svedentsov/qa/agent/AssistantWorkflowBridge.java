package com.svedentsov.qa.agent;

import com.svedentsov.qa.assistant.contract.AssistantWorkflowCommand;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowPort;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowResult;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Agent-side projection that preserves the established AgentResult API. */
public final class AssistantWorkflowBridge {
    private AssistantWorkflowBridge() {
    }

    public static Mono<List<AgentResult>> invoke(
            AssistantWorkflowPort port,
            String goal,
            AgentContext context
    ) {
        return invoke(port, goal, context, null);
    }

    public static Mono<List<AgentResult>> invoke(
            AssistantWorkflowPort port,
            String goal,
            AgentContext context,
            UUID executionId
    ) {
        AgentContext value = context == null ? new AgentContext(Map.of()) : context;
        AssistantWorkflowCommand command = new AssistantWorkflowCommand(
                goal,
                value.sessionId(),
                value.traceId(),
                value.payload(),
                executionId
        );
        return JdkFlowAdapter.flowPublisherToFlux(port.invoke(command))
                .map(AssistantWorkflowBridge::toAgentResult)
                .collectList();
    }

    private static AgentResult toAgentResult(AssistantWorkflowResult result) {
        return new AgentResult(
                result.assistantName(),
                AgentResult.Status.valueOf(result.status().name()),
                result.summary(),
                result.details()
        );
    }
}
