package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.AgentFollowUpContextResolver;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.fast.FastRagEligibilityPolicy;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Universal Facade, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UniversalFacade {

    private final IntentRouter intentRouter;
    private final TaskOrchestrator taskOrchestrator;
    private final List<IntentHandler> handlers;
    private final DialogManager dialogManager;
    private final FastRagEligibilityPolicy fastRagEligibilityPolicy;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentFollowUpContextResolver followUpContextResolver;

    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        return resolveRequestContext(request)
                .flatMap(effectiveRequest -> resolveRoute(effectiveRequest)
                        .flatMap(route -> taskOrchestrator.executeAsync(effectiveRequest, route.handler())));
    }

    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        return resolveRequestContext(request)
                .flatMapMany(effectiveRequest -> resolveRoute(effectiveRequest)
                        .flatMapMany(route -> {
                            Flux<UniversalResponse> stream = taskOrchestrator.executeStream(effectiveRequest, route.handler());
                            if (!shouldAttachRouteTrace(effectiveRequest, route)) {
                                return stream;
                            }
                            return stream.contextWrite(context -> context.put(
                                    AgentWorkflowIntentHandler.ROUTE_TRACE_CONTEXT_KEY,
                                    List.of(route.routeTrace())
                            ));
                        }));
    }

    private Mono<IntentHandler> resolveHandler(UniversalRequest request) {
        return resolveRoute(request).map(ResolvedRoute::handler);
    }

    private Mono<UniversalRequest> resolveRequestContext(UniversalRequest request) {
        if (request == null || followUpContextResolver == null) {
            return Mono.just(request);
        }
        return followUpContextResolver.resolve(request);
    }

    private Mono<ResolvedRoute> resolveRoute(UniversalRequest request) {
        if (isAgentFirstRouteEnabled(request)) {
            return resolveByIntent(request);
        }

        if (request.mode() == InteractionMode.CHAT && hasCustomAgentMention(request)) {
            return Mono.just(route(request, new IntentDecision(QueryIntent.CHITCHAT, "chat_custom_agent_mention")));
        }

        if (shouldRouteToRag(request)) {
            return Mono.just(route(request, new IntentDecision(QueryIntent.RAG_QUERY, "rag_precheck")));
        }

        return resolveByIntent(request);
    }

    private Mono<ResolvedRoute> resolveByIntent(UniversalRequest request) {
        return dialogManager.getHistoryForRequest(request)
                .map(history -> enrichRequestWithHistory(request, history))
                .flatMap(enrichedRequest -> determineIntent(enrichedRequest)
                        .map(decision -> route(enrichedRequest, decision)));
    }

    private boolean isExplicitRagRequest(UniversalRequest request) {
        return !CollectionUtils.isEmpty(request.fileIds()) || !CollectionUtils.isEmpty(request.knowledgePageIds());
    }

    private boolean shouldRouteToRag(UniversalRequest request) {
        var ragRequest = request.toRagQueryRequest();
        if (request.mode() == InteractionMode.AGENT) {
            return isExplicitRagRequest(request)
                    || fastRagEligibilityPolicy.isEligible(routeEligibilityRequest(ragRequest));
        }
        return isExplicitRagRequest(request)
                || request.ragOptions() != null
                || fastRagEligibilityPolicy.isIndexedLookupEligible(ragRequest)
                || fastRagEligibilityPolicy.isControlledNoAnswerEligible(ragRequest);
    }

    private boolean isAgentFirstRouteEnabled(UniversalRequest request) {
        return request.mode() == InteractionMode.AGENT && workflowProperties.isRouteAgentModeFirst();
    }

    private RagQueryRequest routeEligibilityRequest(RagQueryRequest request) {
        if (request == null || request.modelName() == null || request.modelName().isBlank()) {
            return request;
        }
        return new RagQueryRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.topK(),
                request.similarityThreshold(),
                request.fileIds(),
                request.knowledgePageIds(),
                request.promptUsages(),
                null
        );
    }

    private boolean hasCustomAgentMention(UniversalRequest request) {
        return !CollectionUtils.isEmpty(request.agentMentions())
                && request.agentMentions().stream().anyMatch(mention -> mention != null && mention.isCustomAgent());
    }

    private QueryIntent effectiveIntent(QueryIntent intent) {
        return intent == QueryIntent.UNKNOWN ? QueryIntent.RAG_QUERY : intent;
    }

    private IntentHandler findHandlerByIntent(QueryIntent intent) {
        QueryIntent effectiveIntent = effectiveIntent(intent);
        return handlers.stream()
                .filter(h -> h.canHandle() == effectiveIntent)
                .findFirst()
                .orElseGet(() -> handlers.stream()
                        .filter(h -> h.canHandle() == QueryIntent.CHITCHAT)
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("Обработчик по умолчанию не найден")));
    }

    private Mono<IntentDecision> determineIntent(UniversalRequest request) {
        if (request.mode() == InteractionMode.CHAT) {
            if (isDirectInvocation(request)) {
                return Mono.just(new IntentDecision(QueryIntent.DIRECT_INVOCATION, "chat_slash_direct"));
            }
            return Mono.just(new IntentDecision(QueryIntent.CHITCHAT, "chat_mode"));
        }
        if (request.mode() == InteractionMode.AGENT) {
            if (hasCustomAgentMention(request)) {
                return Mono.just(new IntentDecision(QueryIntent.AGENT_WORKFLOW, "agent_custom_agent_mention"));
            }
            if (isDirectInvocation(request)) {
                return Mono.just(new IntentDecision(QueryIntent.AGENT_WORKFLOW, "agent_slash_direct"));
            }
            return Mono.just(new IntentDecision(QueryIntent.AGENT_WORKFLOW, "agent_mode"));
        }
        if (isDirectInvocation(request)) {
            return Mono.just(new IntentDecision(QueryIntent.DIRECT_INVOCATION, "slash_direct"));
        }
        return intentRouter.determineIntent(request)
                .map(intent -> new IntentDecision(intent, "intent_router"));
    }

    private boolean isDirectInvocation(UniversalRequest request) {
        return request.query() != null && request.query().trim().startsWith("/");
    }

    private UniversalRequest enrichRequestWithHistory(UniversalRequest request, List<MessageDto> history) {
        return new UniversalRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.context(),
                history,
                request.ragOptions(),
                request.openApiSource(),
                request.fileIds(),
                request.knowledgePageIds(),
                request.promptUsages(),
                request.agentMentions(),
                request.modelName(),
                request.mode()
        );
    }

    private ResolvedRoute route(UniversalRequest request, IntentDecision decision) {
        QueryIntent intent = effectiveIntent(decision.intent());
        return new ResolvedRoute(findHandlerByIntent(intent), intent, routeTraceEvent(request, intent, decision.reason()));
    }

    private boolean shouldAttachRouteTrace(UniversalRequest request, ResolvedRoute route) {
        return workflowProperties.isEmitTrace()
                && request.mode() == InteractionMode.AGENT
                && route.intent() == QueryIntent.AGENT_WORKFLOW
                && route.routeTrace() != null;
    }

    private Map<String, Object> routeTraceEvent(UniversalRequest request, QueryIntent intent, String reason) {
        if (!workflowProperties.isEmitTrace()) {
            return null;
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", request.mode() == null ? null : request.mode().name());
        details.put("handler", intent.name());
        details.put("reason", reason);
        details.put("routeAgentModeFirst", workflowProperties.isRouteAgentModeFirst());
        details.put("directInvocation", isDirectInvocation(request));
        details.put("customAgentMentions", customAgentMentionCount(request));
        details.put("explicitRagRequest", isExplicitRagRequest(request));
        details.put("ragEligible", shouldRouteToRag(request));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", AgentRuntimeTraceEvent.ROUTE_DECIDED);
        event.put("message", "Запрос направлен в " + intentLabel(intent));
        event.put("details", details);
        return event;
    }

    private String intentLabel(QueryIntent intent) {
        if (intent == null) {
            return "неизвестный обработчик";
        }
        return switch (intent) {
            case RAG_QUERY -> "поиск по базе знаний";
            case BUG_ANALYSIS -> "анализ дефекта";
            case CHITCHAT -> "чат";
            case OPENAPI_QUERY -> "OpenAPI-запрос";
            case CODE_GENERATION -> "генерацию кода";
            case SUMMARIZATION -> "суммаризацию";
            case AGENT_WORKFLOW -> "агентский сценарий";
            case DIRECT_INVOCATION -> "прямой вызов агента";
            case UNKNOWN -> "обработчик по умолчанию";
        };
    }

    private long customAgentMentionCount(UniversalRequest request) {
        if (CollectionUtils.isEmpty(request.agentMentions())) {
            return 0;
        }
        return request.agentMentions().stream()
                .filter(mention -> mention != null && mention.isCustomAgent())
                .count();
    }

    /**
     * Хранит компактный набор данных Intent Decision, передаваемый внутри контура универсального агентского workflow.
     */
    private record IntentDecision(QueryIntent intent, String reason) {
    }

    /**
     * Хранит компактный набор данных Resolved Route, передаваемый внутри контура универсального агентского workflow.
     */
    private record ResolvedRoute(IntentHandler handler, QueryIntent intent, Map<String, Object> routeTrace) {
    }
}
