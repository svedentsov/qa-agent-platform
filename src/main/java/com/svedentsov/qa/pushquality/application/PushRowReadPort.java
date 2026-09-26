package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Project-scoped paginated reads of evaluation rows. */
public interface PushRowReadPort {

    int MAX_PAGE_SIZE = PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    Mono<RowsPage> findRows(
        UUID projectId,
        UUID runId,
        String blockingEvaluatorCode,
        int page,
        int size
    );
}
