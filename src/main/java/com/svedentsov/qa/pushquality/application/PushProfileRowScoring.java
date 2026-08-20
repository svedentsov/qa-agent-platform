package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;

import java.util.Map;
import java.util.Objects;

/**
 * Applies managed-profile results without weakening deterministic hard gates.
 */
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
            || semantic.evaluatorResults().isEmpty()) {
            return source;
        }
        if (profile.scorePolicy() != null
            && profile.scorePolicy().scoreFormula() != null) {
            var scoreSnapshot = Objects.requireNonNull(
                semantic.scoreSnapshot(),
                "numeric semantic completion requires a score snapshot"
            );
            if (!profile.scorePolicy().scoreFormula().formulaDigest().equals(
                scoreSnapshot.formulaDigest()
            )) {
                throw new IllegalArgumentException(
                    "numeric row score formula lineage mismatch"
                );
            }
            if (scoreSnapshot.score() == null) {
                return withDecision(
                    source,
                    aggregator.requireReview(source.decision())
                );
            }
            RowDecision numericDecision = aggregator.aggregateNumericEvaluatorRow(
                new RowInput(
                    source.rowId(),
                    source.findings(),
                    Map.of(),
                    semantic.reviewRequired()
                        || PushCoreEvaluatorFloorPolicy.requiresReview(
                        semantic.evaluatorResults()
                    )
                        || scoreSnapshot.state()
                        != com.svedentsov.qa.pushquality.domain
                        .PushNumericScoringContracts.ScoreState.COMPLETE
                ),
                scoreSnapshot
            );
            return withDecision(source, numericDecision);
        }
        boolean hasContributingEvaluation = semantic.evaluatorResults()
            .stream()
            .anyMatch(result -> result.status()
                == EvaluatorResultStatus.COMPLETED
                && result.score() != null);
        if (!hasContributingEvaluation) {
            boolean reviewRequired = semantic.evaluatorResults().stream()
                .anyMatch(PushEvaluationAggregator
                    ::requiresEvaluatorReview);
            return reviewRequired
                ? withDecision(
                source,
                aggregator.requireReview(source.decision())
            )
                : source;
        }
        var decision = aggregator.aggregateEvaluatorRow(
            new RowInput(
                source.rowId(),
                source.findings(),
                Map.of(),
                semantic.reviewRequired()
            ),
            semantic.evaluatorResults(),
            profile.scorePolicy()
        );
        return withDecision(source, decision);
    }

    private static PersistedRowEvaluation withDecision(
        PersistedRowEvaluation source,
        RowDecision decision
    ) {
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
