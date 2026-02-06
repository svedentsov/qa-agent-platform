package com.example.ragollama.orchestration.handlers;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface IntentHandler {

    QueryIntent canHandle();

    default QueryIntent fallbackIntent() {
        return null;
    }

    Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId);

    Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId);
}
