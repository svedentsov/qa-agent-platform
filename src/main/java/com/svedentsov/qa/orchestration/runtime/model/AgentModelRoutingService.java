package com.svedentsov.qa.orchestration.runtime.model;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Выбирает локальную модель для конкретной цели агентской среды.
 *
 * <p>Сервис сопоставляет планировщик, итоговый ответ, RAG и выполнение возможности с {@link ModelCapability} и
 * использует общий {@link LlmRouterService}. При ошибке маршрутизации выбирается безопасный
 * безопасный резервный вариант FAST_RELIABLE, чтобы агентский цикл не падал из-за частного промаха маршрутизации.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentModelRoutingService {

    private final LlmRouterService llmRouterService;
    private final AgentWorkflowProperties workflowProperties;

    public Mono<AgentModelRouteDecision> route(AgentModelRouteRequest request) {
        ModelCapability capability = selectCapability(request);
        String requestedModel = normalize(request == null ? null : request.requestedModelName());
        return llmRouterService.getModelFor(capability, requestedModel)
                .map(modelName -> new AgentModelRouteDecision(
                        capability,
                        modelName,
                        "ollama",
                        routeReason(request, capability, requestedModel),
                        null
                ))
                .onErrorResume(error -> fallback(capability, requestedModel, error));
    }

    private Mono<AgentModelRouteDecision> fallback(ModelCapability capability, String requestedModel, Throwable error) {
        return llmRouterService.getModelFor(ModelCapability.FAST_RELIABLE, null)
                .map(modelName -> new AgentModelRouteDecision(
                        ModelCapability.FAST_RELIABLE,
                        modelName,
                        "ollama",
                        "fallback_to_fast_reliable",
                        safeError(error)
                ))
                .onErrorReturn(new AgentModelRouteDecision(
                        ModelCapability.FAST_RELIABLE,
                        requestedModel,
                        "ollama",
                        "fallback_route_unresolved",
                        safeError(error)
                ));
    }

    private ModelCapability selectCapability(AgentModelRouteRequest request) {
        if (request != null && request.requestedCapability() != null) {
            return request.requestedCapability();
        }
        AgentModelRoutePurpose purpose = request == null ? AgentModelRoutePurpose.CAPABILITY_EXECUTION : request.purpose();
        if (purpose == AgentModelRoutePurpose.PLANNER) {
            return workflowProperties.getRuntimePlannerCapability();
        }
        if (purpose == AgentModelRoutePurpose.RAG || purpose == AgentModelRoutePurpose.SKILL) {
            return ModelCapability.FAST_RELIABLE;
        }
        if (request != null && request.latencySensitive()) {
            return ModelCapability.FAST_RELIABLE;
        }
        if (request != null && request.capabilityType() == AgentCapabilityType.PIPELINE) {
            return ModelCapability.BALANCED;
        }
        if (request != null && request.capabilityType() == AgentCapabilityType.CUSTOM_AGENT) {
            return ModelCapability.BALANCED;
        }
        Integer estimatedTokens = request == null ? null : request.estimatedInputTokens();
        if (estimatedTokens != null && estimatedTokens > 16_000) {
            return ModelCapability.BALANCED;
        }
        return ModelCapability.BALANCED;
    }

    private String routeReason(AgentModelRouteRequest request, ModelCapability capability, String requestedModel) {
        if (requestedModel != null) {
            return "explicit_model_override";
        }
        AgentModelRoutePurpose purpose = request == null ? null : request.purpose();
        String target = request == null ? null : normalize(request.target());
        return "назначение=%s возможность=%s цель=%s".formatted(
                purpose == null ? "не указано" : purpose.name(),
                capability.name(),
                target == null ? "не указано" : target
        );
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String safeError(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }
}
