package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Freezes the exact evaluator publication selected at explicit start.
 */
public interface PushProfileRuntimeSnapshotResolver {

    /**
     * Resolves a runtime directly from the immutable publication.
     */
    Mono<ProfileRuntimeSnapshot> resolveConfigurable(
        UUID projectId,
        StoredPublication publication,
        SemanticVersionSnapshot runtime,
        Instant capturedAt
    );

}
