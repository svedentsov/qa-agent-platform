package com.svedentsov.qa.orchestration.handlers;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Framework-neutral application handler selected by the orchestration router. */
public interface AssistantIntentHandler {

    QueryIntent intent();

    Mono<Void> execute(AssistantTurnRequest request, UUID taskId);

    Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId);
}
