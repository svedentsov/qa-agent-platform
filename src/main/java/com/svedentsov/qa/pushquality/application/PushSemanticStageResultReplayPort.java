package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Resolves an already persisted immutable stage result during durable replay.
 */
@FunctionalInterface
public interface PushSemanticStageResultReplayPort {

    Mono<ReplayReference> find(
        PushSemanticBatchAccess access,
        UUID semanticExecutionId,
        UUID stageAttemptId
    );

    record ReplayReference(
        UUID stageResultId,
        String outputFingerprint,
        int resultCount
    ) {

        public ReplayReference {
            Objects.requireNonNull(stageResultId, "stageResultId");
            if (outputFingerprint == null
                || !outputFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "outputFingerprint must be a lowercase SHA-256 hash"
                );
            }
            if (resultCount < 1 || resultCount > 8) {
                throw new IllegalArgumentException(
                    "semantic replay result count is invalid"
                );
            }
        }
    }
}
