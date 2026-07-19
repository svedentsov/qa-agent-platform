package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

/**
 * Neutral transaction boundary for QA-assistant operations that must commit atomically.
 */
public interface QaAssistantTransactionBoundary {

    <T> Mono<T> execute(Mono<T> operation);
}
