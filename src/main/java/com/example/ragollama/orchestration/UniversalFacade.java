package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.handlers.ConversationContinuityHandler;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class UniversalFacade {

    private final IntentRouter intentRouter;
    private final TaskOrchestrator taskOrchestrator;
    private final List<IntentHandler> handlers;
    private final ConversationContinuityHandler continuityHandler;
    private final DialogManager dialogManager;
    private final Map<QueryIntent, IntentHandler> handlerMap = new EnumMap<>(QueryIntent.class);

    @PostConstruct
    public void init() {
        handlers.forEach(handler -> {
            if (handler.canHandle() != null) {
                handlerMap.put(handler.canHandle(), handler);
            }
            if (handler.fallbackIntent() != null) {
                handlerMap.put(handler.fallbackIntent(), handler);
            }
        });
    }

    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        return findHandler(request)
                .flatMap(handler -> taskOrchestrator.executeAsync(request, handler));
    }

    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        return findHandler(request)
                .flatMapMany(handler -> taskOrchestrator.executeStream(request, handler));
    }

    private Mono<IntentHandler> findHandler(UniversalRequest request) {
        if (!CollectionUtils.isEmpty(request.fileIds()) || !CollectionUtils.isEmpty(request.knowledgePageIds())) {
            log.info("Explicit context attachments detected. Routing to RAG engine.");
            return Mono.just(getHandlerForIntent(QueryIntent.RAG_QUERY));
        }

        return dialogManager.getHistoryForRequest(request)
                .flatMap(history -> {
                    UniversalRequest enrichedRequest = new UniversalRequest(
                            request.query(),
                            request.sessionId(),
                            request.parentMessageId(),
                            request.context(),
                            history,
                            request.ragOptions(),
                            request.openApiSource(),
                            request.fileIds(),
                            request.knowledgePageIds()
                    );

                    return continuityHandler.isConversational(enrichedRequest)
                            .flatMap(isConversational -> isConversational
                                    ? Mono.just((IntentHandler) continuityHandler)
                                    : intentRouter.determineIntent(enrichedRequest).map(this::getHandlerForIntent));
                });
    }

    private IntentHandler getHandlerForIntent(QueryIntent intent) {
        QueryIntent effectiveIntent = (intent == QueryIntent.UNKNOWN) ? QueryIntent.RAG_QUERY : intent;
        IntentHandler handler = handlerMap.get(effectiveIntent);
        if (handler == null) {
            log.error("Critical: No handler registered for intent {}", effectiveIntent);
            return handlerMap.get(QueryIntent.CHITCHAT);
        }
        return handler;
    }
}
