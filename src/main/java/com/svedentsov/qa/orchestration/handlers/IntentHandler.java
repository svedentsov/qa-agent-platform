package com.svedentsov.qa.orchestration.handlers;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Intent Handler для контура маршрутизации намерений.
 */
public interface IntentHandler {

    QueryIntent canHandle();

    default QueryIntent fallbackIntent() {
        return null;
    }

    Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId);

    Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId);
}
