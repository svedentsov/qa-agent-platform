package com.example.ragollama.orchestration.handlers;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import reactor.core.publisher.Flux;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface IntentHandler {

    QueryIntent canHandle();

    default QueryIntent fallbackIntent() {
        return null;
    }

    CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId);

    Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId);
}
