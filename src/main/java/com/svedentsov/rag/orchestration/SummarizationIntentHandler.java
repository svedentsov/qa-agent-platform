package com.svedentsov.rag.orchestration;

import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.rag.orchestration.handlers.IntentHandler;
import com.svedentsov.rag.summarization.SummarizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SummarizationIntentHandler implements IntentHandler {

    private final SummarizationService summarizationService;
    private final ChatIntentHandler chatIntentHandler;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.SUMMARIZATION;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        if (request.context() == null || request.context().isBlank()) {
            return chatIntentHandler.handleSync(request, taskId);
        }
        return summarizationService.summarizeAsync(request.context(), null)
                .map(summary -> UniversalSyncResponse.from(summary, canHandle()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        if (request.context() == null || request.context().isBlank()) {
            return chatIntentHandler.handleStream(request, taskId);
        }
        return summarizationService.summarizeAsync(request.context(), null)
                .map(UniversalResponse::from)
                .flux();
    }
}
