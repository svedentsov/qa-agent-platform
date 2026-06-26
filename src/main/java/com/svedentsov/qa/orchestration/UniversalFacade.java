package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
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

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UniversalFacade {

    private final IntentRouter intentRouter;
    private final TaskOrchestrator taskOrchestrator;
    private final List<IntentHandler> handlers;
    private final DialogManager dialogManager;
    private final FastRagEligibilityPolicy fastRagEligibilityPolicy;

    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        return resolveHandler(request)
                .flatMap(handler -> taskOrchestrator.executeAsync(request, handler));
    }

    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        return resolveHandler(request)
                .flatMapMany(handler -> taskOrchestrator.executeStream(request, handler));
    }

    private Mono<IntentHandler> resolveHandler(UniversalRequest request) {
        if (hasCustomAgentMention(request)) {
            return Mono.just(findHandlerByIntent(QueryIntent.CHITCHAT));
        }

        if (shouldRouteToRag(request)) {
            return Mono.just(findHandlerByIntent(QueryIntent.RAG_QUERY));
        }

        return dialogManager.getHistoryForRequest(request)
                .map(history -> enrichRequestWithHistory(request, history))
                .flatMap(enrichedRequest -> determineIntent(enrichedRequest)
                        .map(this::findHandlerByIntent));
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

    private IntentHandler findHandlerByIntent(QueryIntent intent) {
        QueryIntent effectiveIntent = (intent == QueryIntent.UNKNOWN) ? QueryIntent.RAG_QUERY : intent;

        return handlers.stream()
                .filter(h -> h.canHandle() == effectiveIntent)
                .findFirst()
                .orElseGet(() -> handlers.stream()
                        .filter(h -> h.canHandle() == QueryIntent.CHITCHAT)
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No default handler found")));
    }

    private Mono<QueryIntent> determineIntent(UniversalRequest request) {
        if (isDirectInvocation(request)) {
            return Mono.just(QueryIntent.DIRECT_INVOCATION);
        }
        if (request.mode() == InteractionMode.CHAT) {
            return Mono.just(QueryIntent.CHITCHAT);
        }
        if (request.mode() == InteractionMode.AGENT) {
            return Mono.just(QueryIntent.AGENT_WORKFLOW);
        }
        return intentRouter.determineIntent(request);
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
}
