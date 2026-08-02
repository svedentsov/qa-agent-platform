package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

/**
 * Backend-only persistence boundary for reducer-accepted semantic findings.
 * The semantic agent never receives this port or a capability accepted by it.
 */
@FunctionalInterface
public interface PushSemanticFindingPort {

    Mono<SemanticFindingWriteResult> putIfAbsent(
            ReducerAcceptedSemanticFindingWrite write
    );

    record SemanticFindingWriteResult(
            java.util.UUID findingId,
            String findingFingerprint,
            boolean replay
    ) {
    }
}
