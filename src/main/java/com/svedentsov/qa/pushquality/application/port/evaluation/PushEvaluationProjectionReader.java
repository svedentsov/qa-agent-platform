package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchFacts;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Reads bounded aggregate projections after immutable fact publication.
 */
public interface PushEvaluationProjectionReader {

    Mono<Long> countCompletedEvaluations(UUID projectId, UUID runId);

    /**
     * Counts rows where a requested semantic evaluator did not produce a
     * usable result. Non-applicable checks (SKIPPED) are not failures.
     */
    Mono<Long> countPartialEvaluations(
        UUID projectId,
        UUID runId
    );

    Mono<Map<String, Long>> loadFindingCounts(
        UUID projectId,
        UUID runId
    );

    Mono<BatchFacts> loadBatchFacts(UUID projectId, UUID runId);
}
