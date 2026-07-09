package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderPlannerRequestFactory;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Планировщик агентской среды, который выбирает действия на стороне модели.
 *
 * <p>Планировщик выбирает следующий {@link AgentRuntimeDecision} на основе
 * текущего запроса, каталога возможностей и предыдущих наблюдений. Локальный
 * controlled stop не выбирает конкретную capability: он только завершает попытку
 * контролируемым runtime-ответом.</p>
 */
@Slf4j
@Primary
@Service
public class ModelNativeAgentRuntimePlanner implements AgentRuntimePlanner {

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeModeMetrics runtimeModeMetrics;
    private final AgentRuntimePlannerCapabilityLookup capabilityLookup = new AgentRuntimePlannerCapabilityLookup();
    private final AgentRuntimePlannerDecisionMapper decisionMapper = new AgentRuntimePlannerDecisionMapper(capabilityLookup);

    public ModelNativeAgentRuntimePlanner(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            DefaultAgentRuntimePlanner fallbackPlanner,
            AgentWorkflowProperties workflowProperties
    ) {
        this(
                llmClient,
                objectMapper,
                jsonExtractorUtil,
                fallbackPlanner,
                workflowProperties,
                AgentRuntimeModeMetrics.noop()
        );
    }

    @Autowired
    public ModelNativeAgentRuntimePlanner(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            DefaultAgentRuntimePlanner fallbackPlanner,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeModeMetrics runtimeModeMetrics
    ) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
    }

    /**
     * Возвращает следующее действие цикла агентской среды.
     *
     * <p>Метод обращается к планировщику на стороне модели. Любая ошибка
     * формата решения должна превращаться в наблюдаемое восстановление или
     * controlled stop, а не в немой сбой чата.</p>
     */
    @Override
    public Mono<AgentRuntimeDecision> decide(AgentRuntimeState state) {
        if (!workflowProperties.isRuntimeModelPlannerEnabled()) {
            return Mono.just(controlledStopDecision("Модельный планировщик агентского режима отключен конфигурацией."));
        }
        return Mono.defer(() -> callPlannerWithUsage(prompt(state), workflowProperties.getRuntimePlannerCapability(), state)
                        .timeout(plannerTimeout())
                        .map(response -> decisionRepairService().parseDecision(response.text(), state)
                                .withProviderUsage(new AgentRuntimeProviderUsage(
                                        response.promptTokens(),
                                        response.completionTokens(),
                                        "runtime-planner"
                                ))))
                .onErrorResume(error -> {
                    if (error instanceof AgentRuntimePlannerRepairException) {
                        return Mono.error(error);
                    }
                    log.warn(
                            "Планировщик модели агентского режима завершился ошибкой, используется controlled stop: {}",
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.just(controlledStopDecision(
                            "Планировщик модели не вернул безопасное действие: " + AgentRuntimeLogSanitizer.errorSummary(error)
                    ));
                });
    }

    private AgentRuntimeDecision controlledStopDecision(String reason) {
        String safeReason = reason == null || reason.isBlank()
                ? "Планировщик модели не смог выбрать безопасное действие."
                : reason;
        return AgentRuntimeDecision.controlledStop(safeReason);
    }

    private Mono<UnifiedLlmClient.TokenUsageResponse> callPlannerWithUsage(
            String prompt,
            ModelCapability capability,
            AgentRuntimeState state
    ) {
        AgentRuntimeProviderPlannerRequestFactory providerRequestFactory = providerRequestFactory();
        if (providerRequestFactory.usesConfiguredProviderPlanner()) {
            return llmClient.callForJsonWithTokenUsage(prompt, capability, providerRequestFactory.requestOptions(state));
        }
        return llmClient.callForJsonWithTokenUsage(prompt, capability);
    }

    private AgentRuntimeProviderPlannerRequestFactory providerRequestFactory() {
        return new AgentRuntimeProviderPlannerRequestFactory(workflowProperties, objectMapper, runtimeModeMetrics);
    }

    private String prompt(AgentRuntimeState state) {
        AgentRuntimePlannerPromptFactory promptFactory = new AgentRuntimePlannerPromptFactory(objectMapper);
        if (shouldUseFinalAnswerRepairPrompt(state)) {
            return promptFactory.finalAnswerRepairPrompt(state);
        }
        return promptFactory.prompt(state);
    }

    private boolean shouldUseFinalAnswerRepairPrompt(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        AgentRuntimeObservation latestObservation = state.observations().get(state.observations().size() - 1);
        return state.observations().stream().allMatch(this::isPlannerRepairObservation)
                && isFinalAnswerMissingRepair(latestObservation);
    }

    private boolean isPlannerRepairObservation(AgentRuntimeObservation observation) {
        return observation != null && "RUNTIME_PLANNER_REPAIR".equals(observation.capabilityName());
    }

    private boolean isFinalAnswerMissingRepair(AgentRuntimeObservation observation) {
        if (!isPlannerRepairObservation(observation) || observation.details() == null) {
            return false;
        }
        Object decisionType = observation.details().get("decisionType");
        Object repairCode = observation.details().get("repairCode");
        return decisionType != null
                && "FINAL_ANSWER".equalsIgnoreCase(decisionType.toString())
                && repairCode == null;
    }

    private AgentRuntimeDecisionRepairService decisionRepairService() {
        return new AgentRuntimeDecisionRepairService(objectMapper, jsonExtractorUtil, decisionMapper);
    }

    private Duration plannerTimeout() {
        int seconds = workflowProperties.getRuntimeMaxDurationSeconds();
        return Duration.ofSeconds(Math.max(5, seconds));
    }
}

