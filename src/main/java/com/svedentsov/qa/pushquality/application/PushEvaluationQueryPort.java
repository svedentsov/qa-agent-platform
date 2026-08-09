package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Project-scoped read port for Push Quality status and row-list resources.
 */
public interface PushEvaluationQueryPort {

    int MAX_PAGE_SIZE = PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    Mono<StatusProjection> findStatus(UUID projectId, UUID runId);

    Mono<RunHistoryPage> findHistory(
            UUID projectId,
            int page,
            int size
    );

    default Mono<RunHistoryPage> findHistory(
            UUID projectId,
            int page,
            int size,
            String auditApiVersion
    ) {
        return findHistory(projectId, page, size);
    }

    Mono<RowsPage> findRows(UUID projectId, UUID runId, int page, int size);
}
