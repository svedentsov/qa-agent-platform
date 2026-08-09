package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Owns run admission and source-availability reads. */
public interface PushRunRepositoryPort {

    Mono<Run> insertDraft(Run draft, long sourceBytes);

    default Mono<Run> insertDraft(
            Run draft,
            long sourceBytes,
            String auditApiVersion
    ) {
        if (!"V1".equals(auditApiVersion)) {
            return Mono.error(new UnsupportedOperationException(
                    "Versioned Push audit upload is not supported"
            ));
        }
        return insertDraft(draft, sourceBytes);
    }

    Mono<Run> findById(UUID runId);

    /**
     * Returns the durable HTTP contract negotiated when the source was
     * uploaded. The value is one of {@code V1} or {@code V3}.
     */
    default Mono<String> findAuditApiVersion(
            UUID projectId,
            UUID runId
    ) {
        return Mono.empty();
    }

    Mono<SourceAccess> findSourceAccess(UUID runId);

    Mono<PublishedProfile> findPublishedProfile(UUID projectId, UUID profileId);

    default Flux<EvaluationProfileOption> listPublishedProfiles(
            UUID projectId
    ) {
        return Flux.empty();
    }

    Mono<Run> start(StartCommit commit);

    default Mono<Run> findRescoreByIdempotency(
            UUID projectId,
            String ownerId,
            UUID parentRunId,
            String idempotencyKeyHash
    ) {
        return Mono.empty();
    }

    default Mono<Run> rescore(RescoreCommit commit) {
        return Mono.error(new UnsupportedOperationException(
                "Full-batch rescore is not supported"
        ));
    }
}
