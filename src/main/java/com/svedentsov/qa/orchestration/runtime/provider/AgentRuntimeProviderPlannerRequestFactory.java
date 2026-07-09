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
        return workflowProperties.getRuntimePlannerProvider() == LlmProvider.OPENAI;
    }

    public LlmRequestOptions requestOptions(AgentRuntimeState state) {
        boolean useProviderTools = workflowProperties.isRuntimePlannerProviderToolsEnabled()
                && workflowProperties.getRuntimePlannerProvider() == LlmProvider.OPENAI;
        LlmRequestOptions options = new LlmRequestOptions(
                workflowProperties.getRuntimePlannerProvider(),
                workflowProperties.getRuntimePlannerModelName(),
                !useProviderTools,
                false,
                null
        );
        if (!useProviderTools) {
            return options;
        }
        LlmRequestOptions toolOptions = options.withTools(
                AgentRuntimeProviderToolSchema.definitions(state == null ? null : state.catalog(), runtimeModeMetrics),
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
}
