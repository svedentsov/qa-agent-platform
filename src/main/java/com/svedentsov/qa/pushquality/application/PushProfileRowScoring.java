package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;

import java.util.Map;
import java.util.Objects;

/** Applies managed-profile results without weakening deterministic hard gates. */
final class PushProfileRowScoring {

    private PushProfileRowScoring() {
    }

    static PersistedRowEvaluation apply(
            PushEvaluationAggregator aggregator,
            PersistedRowEvaluation source,
            SemanticCompletion semantic,
            ProfileRuntimeSnapshot profile
    ) {
        Objects.requireNonNull(aggregator, "aggregator");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(semantic, "semantic");
        if (profile == null
                || !profile.managed()
                || profile.scorePolicy() == null
                || semantic.profileEvaluations().isEmpty()) {
            return source;
        }
        var decision = aggregator.aggregateProfileRow(
                new RowInput(
                        source.rowId(),
                        source.findings(),
                        Map.of(),
                        semantic.reviewRequired()
                ),
                semantic.profileEvaluations(),
                profile.scorePolicy()
        );
        return new PersistedRowEvaluation(
                source.rowId(),
                source.originRowId(),
                source.contentRevisionId(),
                source.rowEvaluationId(),
                source.rowNumber(),
                source.userIdHmac(),
                source.contentHash(),
                source.evaluationFingerprint(),
                source.findings(),
                decision,
                source.duplicateSignal(),
                source.contentMeasurements(),
                source.evaluatedAt()
        );
    }
}
