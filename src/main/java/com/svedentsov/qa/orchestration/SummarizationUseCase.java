package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.summarization.SummarizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Typed summarization use case selected by the assistant router. */
@Service
@RequiredArgsConstructor
public class SummarizationUseCase implements AssistantIntentHandler {

    private final SummarizationService summarizationService;
    private final ChatApplicationService chatApplicationService;

    @Override
    public QueryIntent intent() {
        return QueryIntent.SUMMARIZATION;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        if (hasNoContext(request)) {
            return chatApplicationService.execute(request, taskId);
        }
        return summarizationService.summarizeAsync(request.context(), null).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        if (hasNoContext(request)) {
            return chatApplicationService.streamTurn(request, taskId);
        }
        return summarizationService.summarizeAsync(request.context(), null)
            .map(summary -> (AssistantStreamEvent) new AssistantStreamEvent.Content(summary))
            .flux();
    }

    private boolean hasNoContext(AssistantTurnRequest request) {
        return request.context() == null || request.context().isBlank();
    }
}
