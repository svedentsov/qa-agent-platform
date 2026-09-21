package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Writes immutable evaluation facts under the caller-owned fence.
 */
public interface PushEvaluationFactWriter {

    Mono<Void> persistEvaluations(
        ClaimedJob job,
        EvaluationContext context,
        List<PersistedRowEvaluation> evaluations
    );

    Mono<Void> persistEvaluationDraft(
        ClaimedJob job,
        EvaluationContext context,
        PersistedRowEvaluation evaluation
    );

    Mono<Void> completeSemanticEvaluation(
        ClaimedJob job,
        EvaluationContext context,
        PersistedRowEvaluation evaluation,
        SemanticCompletion semantic
    );
}
