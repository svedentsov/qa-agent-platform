package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Project-scoped status and history reads for Push Quality runs. */
public interface PushRunReadPort {

    Mono<StatusProjection> findStatus(UUID projectId, UUID runId);

    Mono<RunHistoryPage> findHistory(
        UUID projectId,
        int page,
        int size,
        String auditApiVersion
    );
}
