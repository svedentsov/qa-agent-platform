package com.svedentsov.rag.orchestration.handlers;

import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.orchestration.dto.UniversalSyncResponse;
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
