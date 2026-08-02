package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchFacts;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/** Reads bounded aggregate projections after immutable fact publication. */
public interface PushEvaluationProjectionReader {

    Mono<Long> countCompletedEvaluations(UUID projectId, UUID runId);

    default Mono<Map<String, Long>> loadFindingCounts(
            UUID projectId,
            UUID runId
    ) {
        return Mono.just(Map.of());
    }

    Mono<BatchFacts> loadBatchFacts(UUID projectId, UUID runId);
}
