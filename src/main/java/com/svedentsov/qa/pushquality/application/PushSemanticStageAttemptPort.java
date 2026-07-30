package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Durable compare-and-set boundary for immutable semantic attempt identity.
 */
public interface PushSemanticStageAttemptPort {

    Mono<AttemptWriteResult> putQueuedIfAbsent(
            PushSemanticStageAttempt attempt
    );

    Mono<PushSemanticStageAttempt> markRunning(
            PushSemanticStageAttempt running
    );

    Mono<PushSemanticStageAttempt> finish(
            PushSemanticStageAttempt terminal
    );

    Mono<PushSemanticStageAttempt> find(UUID attemptId);

    record AttemptWriteResult(
            PushSemanticStageAttempt attempt,
            boolean replay
    ) {
    }
}
