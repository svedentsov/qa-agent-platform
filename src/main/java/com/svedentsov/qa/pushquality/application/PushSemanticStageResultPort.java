package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

/**
 * The sole agent-write boundary. It stores only structurally validated typed
 * task results and cannot create domain findings.
 */
@FunctionalInterface
public interface PushSemanticStageResultPort {

    Mono<StageResultWriteResult> putIfAbsent(
            ValidatedSemanticStageResultWrite write
    );

    record StageResultWriteResult(
            java.util.UUID stageResultId,
            String outputFingerprint,
            boolean replay
    ) {
    }
}
