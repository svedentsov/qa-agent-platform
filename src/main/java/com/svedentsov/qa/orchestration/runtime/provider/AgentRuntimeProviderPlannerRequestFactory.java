package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;

/**
 * Собирает специфичные для провайдера параметры запроса нативного для модели планировщика.
 *
 * <p>Основной планировщик не должен знать детали function-tool schema,
 * продолжение с состоянием и полезную нагрузку вывода инструмента провайдера. Этот класс оставляет
 * такие детали рядом и делает их отдельным кандидатом на дальнейшее удаление,
 * если внешние инструменты провайдера окончательно не нужны.</p>
 */
public final class AgentRuntimeProviderPlannerRequestFactory {

    private final AgentWorkflowProperties workflowProperties;
    private final ObjectMapper objectMapper;
    private final AgentRuntimeModeMetrics runtimeModeMetrics;

    public AgentRuntimeProviderPlannerRequestFactory(
            AgentWorkflowProperties workflowProperties,
            ObjectMapper objectMapper
    ) {
        this(workflowProperties, objectMapper, AgentRuntimeModeMetrics.noop());
    }

    public AgentRuntimeProviderPlannerRequestFactory(
            AgentWorkflowProperties workflowProperties,
            ObjectMapper objectMapper,
            AgentRuntimeModeMetrics runtimeModeMetrics
    ) {
        this.workflowProperties = workflowProperties;
        this.objectMapper = objectMapper;
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
    }

    public boolean usesConfiguredProviderPlanner() {
        return usesConfiguredProviderPlanner(null);
    }

    public boolean usesConfiguredProviderPlanner(AgentRuntimeState state) {
        String modelName = plannerModelName(state);
        return workflowProperties.getRuntimePlannerProvider() == LlmProvider.OPENAI
                || (modelName != null && !modelName.isBlank());
    }

    public LlmRequestOptions requestOptions(AgentRuntimeState state) {
        boolean useProviderTools = workflowProperties.isRuntimePlannerProviderToolsEnabled()
                && workflowProperties.getRuntimePlannerProvider() == LlmProvider.OPENAI;
        LlmRequestOptions options = new LlmRequestOptions(
                workflowProperties.getRuntimePlannerProvider(),
                plannerModelName(state),
                !useProviderTools,
                false,
                null
        );
        if (!useProviderTools) {
            return options;
        }
        LlmRequestOptions toolOptions = options.withTools(
                AgentRuntimeProviderToolSchema.definitions(state, runtimeModeMetrics),
                "required"
        );
        if (!workflowProperties.isRuntimePlannerProviderStatefulContinuationEnabled()) {
            return toolOptions;
        }
        LlmRequestOptions storedToolOptions = toolOptions.withStore(true);
        return AgentRuntimeProviderToolContinuation.from(state, objectMapper)
                .map(continuation -> storedToolOptions.withProviderContinuation(
                        continuation.previousResponseId(),
                        continuation.inputItems()
                ))
                .orElse(storedToolOptions);
    }

    private String plannerModelName(AgentRuntimeState state) {
        if (state != null && state.request() != null
                && state.request().modelName() != null && !state.request().modelName().isBlank()) {
            // An explicit model selection is part of the accepted request contract. Auto-mode
            // sends no model and therefore still falls back to the server policy below.
            return state.request().modelName().trim();
        }
        String configured = workflowProperties.getRuntimePlannerModelName();
        return configured == null || configured.isBlank() ? null : configured.trim();
    }
}
