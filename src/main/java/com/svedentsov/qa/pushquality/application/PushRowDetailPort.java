package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewCommand;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetailSnapshot;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Project-scoped persistence boundary for row detail and append-only reviews.
 */
public interface PushRowDetailPort {

    Mono<RowDetailSnapshot> find(
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId
    );

    Mono<ReviewResult> review(ReviewCommand command);

    Mono<Void> rebuildProjection(
            UUID projectId,
            UUID rowEvaluationId
    );
}
