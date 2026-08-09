package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Freezes the exact evaluator publication selected at explicit start. */
public interface PushProfileRuntimeSnapshotResolver {

    Mono<ProfileRuntimeSnapshot> resolve(
            UUID projectId,
            PublishedProfile profile,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    );

    /**
     * Resolves a runtime directly from the immutable publication.
     */
    default Mono<ProfileRuntimeSnapshot> resolveConfigurable(
            UUID projectId,
            StoredPublication publication,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    ) {
        return Mono.error(new UnsupportedOperationException(
                "Configurable evaluator runtime is unavailable"
        ));
    }

}
