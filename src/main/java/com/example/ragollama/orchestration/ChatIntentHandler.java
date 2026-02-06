package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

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
