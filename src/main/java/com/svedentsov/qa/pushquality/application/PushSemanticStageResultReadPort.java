package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Backend-only read boundary for one encrypted semantic stage result.
 *
 * <p>The caller must present the original batch capability together with the
 * exact execution and output fingerprint returned by the agent. Implementors
 * fail closed before reading private bytes when any binding differs.</p>
 */
@FunctionalInterface
public interface PushSemanticStageResultReadPort {

    Mono<PushSemanticTaskOutput> read(
            PushSemanticBatchAccess access,
            UUID stageResultId,
            UUID semanticExecutionId,
            UUID stageAttemptId,
            String outputFingerprint
    );
}
