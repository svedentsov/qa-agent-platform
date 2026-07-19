package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerModelPort;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerModelResponse;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

@Component
public class UnifiedLlmAgentRuntimePlannerAdapter implements AgentRuntimePlannerModelPort {
    private final UnifiedLlmClient llmClient;
    private final AgentRuntimeProviderPlannerRequestFactory requestFactory;

    public UnifiedLlmAgentRuntimePlannerAdapter(
            UnifiedLlmClient llmClient,
            AgentWorkflowProperties workflowProperties,
            ObjectMapper objectMapper,
            AgentRuntimeModeMetrics runtimeModeMetrics
    ) {
        this.llmClient = Objects.requireNonNull(llmClient, "llmClient");
        this.requestFactory = new AgentRuntimeProviderPlannerRequestFactory(
                workflowProperties, objectMapper, runtimeModeMetrics);
    }

    @Override
    public Mono<AgentRuntimePlannerModelResponse> plan(
            String prompt,
            ModelCapability capability,
            AgentRuntimeState state
    ) {
        Mono<UnifiedLlmClient.TokenUsageResponse> call = requestFactory.usesConfiguredProviderPlanner(state)
                ? llmClient.callForJsonWithTokenUsage(prompt, capability, requestFactory.requestOptions(state))
                : llmClient.callForJsonWithTokenUsage(prompt, capability);
        return call.map(response -> new AgentRuntimePlannerModelResponse(
                response.text(), response.promptTokens(), response.completionTokens()));
    }
}
