package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderPlannerRequestFactory;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Планировщик агентской среды, который предпочитает решения на стороне модели,
 * но сохраняет локальные детерминированные ограничения.
 *
 * <p>Планировщик выбирает следующий {@link AgentRuntimeDecision} на основе
 * текущего запроса, каталога возможностей и предыдущих наблюдений. Внутри
 * остаются детерминированные правила, вызов модели и резервный переход; разбор и восстановление
 * вынесен в отдельный сервис.</p>
 */
@Slf4j
@Primary
@Service
@RequiredArgsConstructor
public class ModelNativeAgentRuntimePlanner implements AgentRuntimePlanner {

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final DefaultAgentRuntimePlanner fallbackPlanner;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimePlannerCapabilityLookup capabilityLookup = new AgentRuntimePlannerCapabilityLookup();
    private final AgentRuntimePlannerDecisionMapper decisionMapper = new AgentRuntimePlannerDecisionMapper(capabilityLookup);
    private final AgentRuntimeExplicitCommandParser explicitCommandParser = new AgentRuntimeExplicitCommandParser(capabilityLookup);
    private final AgentRuntimeDeterministicDecisionPolicy deterministicPolicy =
            new AgentRuntimeDeterministicDecisionPolicy(capabilityLookup, explicitCommandParser);

    /**
     * Возвращает следующее действие цикла агентской среды.
     *
     * <p>Метод сначала применяет безопасные детерминированные правила, затем при
     * необходимости обращается к планировщику на стороне модели. Любая ошибка
     * формата решения должна превращаться в наблюдаемое восстановление или резервный переход
     * поведение, а не в немой сбой чата.</p>
     */
    @Override
    public Mono<AgentRuntimeDecision> decide(AgentRuntimeState state) {
        if (!workflowProperties.isRuntimeModelPlannerEnabled()) {
            return fallbackPlanner.decide(state);
        }
        AgentRuntimeDecision slashMentionDecision = deterministicPolicy.slashMentionDecision(state);
        if (slashMentionDecision != null) {
            return Mono.just(slashMentionDecision);
        }
        AgentRuntimeDecision ragObservationAnswer = deterministicPolicy.ragObservationAnswer(state);
        if (ragObservationAnswer != null) {
            return Mono.just(ragObservationAnswer);
        }
        AgentRuntimeDecision knowledgeLookupDecision = deterministicPolicy.knowledgeLookupDecision(state);
        if (knowledgeLookupDecision != null) {
            return Mono.just(knowledgeLookupDecision);
        }
        AgentRuntimeDecision delegatedMentionDecision = deterministicPolicy.delegatedMentionDecision(state);
        if (delegatedMentionDecision != null) {
            return Mono.just(delegatedMentionDecision);
        }
        AgentRuntimeDecision explicitDecision = explicitCommandParser.explicitTargetDecision(state);
        if (explicitDecision != null) {
            return Mono.just(explicitDecision);
        }
        AgentRuntimeDecision controlDecision = deterministicPolicy.runtimeControlDecision(state);
        if (controlDecision != null) {
            return Mono.just(controlDecision);
        }
        AgentRuntimeDecision explicitSessionSearchAnswer = deterministicPolicy.explicitSessionSearchAnswer(state);
        if (explicitSessionSearchAnswer != null) {
            return Mono.just(explicitSessionSearchAnswer);
        }
        AgentRuntimeDecision explicitSkillViewAnswer = deterministicPolicy.explicitSkillViewAnswer(state);
        if (explicitSkillViewAnswer != null) {
            return Mono.just(explicitSkillViewAnswer);
        }
        AgentRuntimeDecision delegatedAgentObservationAnswer = deterministicPolicy.delegatedAgentObservationAnswer(state);
        if (delegatedAgentObservationAnswer != null) {
            return Mono.just(delegatedAgentObservationAnswer);
        }
        AgentRuntimeDecision slashMentionAgentAnswer = deterministicPolicy.slashMentionAgentAnswer(state);
        if (slashMentionAgentAnswer != null) {
            return Mono.just(slashMentionAgentAnswer);
        }
        AgentRuntimeDecision explicitAgentCallAnswer = deterministicPolicy.explicitAgentCallAnswer(state);
        if (explicitAgentCallAnswer != null) {
            return Mono.just(explicitAgentCallAnswer);
        }
        AgentRuntimeDecision explicitDelegationAnswer = deterministicPolicy.explicitDelegationAnswer(state);
        if (explicitDelegationAnswer != null) {
            return Mono.just(explicitDelegationAnswer);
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
                            "Планировщик модели агентского режима завершился ошибкой, используется эвристический планировщик: {}",
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return fallbackPlanner.decide(state);
                });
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
        return new AgentRuntimeProviderPlannerRequestFactory(workflowProperties, objectMapper);
    }

    private String prompt(AgentRuntimeState state) {
        return new AgentRuntimePlannerPromptFactory(objectMapper).prompt(state);
    }

    private AgentRuntimeDecisionRepairService decisionRepairService() {
        return new AgentRuntimeDecisionRepairService(objectMapper, jsonExtractorUtil, decisionMapper);
    }

    private Duration plannerTimeout() {
        int seconds = workflowProperties.getRuntimeMaxDurationSeconds();
        return Duration.ofSeconds(Math.max(5, Math.min(30, seconds)));
    }
}
