package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/** Reads immutable input context required by an evaluation stage. */
public interface PushEvaluationContextReader {

    Mono<EvaluationContext> loadEvaluationContext(UUID projectId, UUID runId);

    default Mono<Boolean> verifyPersistedCorrection(
            EvaluationContext context
    ) {
        return Mono.just(false);
    }

    default Mono<EvaluationContext> loadCompletedEvaluationContext(
            UUID projectId,
            UUID runId
    ) {
        return Mono.empty();
    }

    default Mono<EvaluationContext> loadAggregationContext(
            UUID projectId,
            UUID runId
    ) {
        return Mono.empty();
    }

    Mono<List<CorpusRow>> loadCorpusRows(UUID projectId, UUID runId);
}
