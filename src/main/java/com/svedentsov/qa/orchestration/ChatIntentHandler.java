package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Описывает вложенный компонент Chat Intent Handler, используемый в контуре универсального агентского workflow.
 */
@Service
@RequiredArgsConstructor
public class ChatIntentHandler implements IntentHandler {

    private final ChatApplicationService chatApplicationService;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.CHITCHAT;
    }

    @Override
    public QueryIntent fallbackIntent() {
        return QueryIntent.UNKNOWN;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return chatApplicationService.processChatRequestAsync(request.toChatRequest(), taskId)
                .map(response -> UniversalSyncResponse.from(response, canHandle()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return chatApplicationService.processChatRequestStream(request.toChatRequest(), taskId);
    }
}
