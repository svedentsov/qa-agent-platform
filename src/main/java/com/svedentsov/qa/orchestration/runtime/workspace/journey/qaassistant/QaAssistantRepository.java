package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

import java.util.UUID;

public interface QaAssistantRepository {

    Mono<QaAssistantContracts.AssistantSessionSnapshot> append(
        QaAssistantContracts.AssistantSessionSnapshot snapshot
    );

    Mono<QaAssistantContracts.AssistantSessionSnapshot> latest(UUID sessionId);

    Mono<QaAssistantContracts.AssistantSessionSnapshot> findByIdempotencyKey(
        UUID sessionId,
        String idempotencyKey
    );
}
