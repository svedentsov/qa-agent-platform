package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileRowScoringTest {

    @Test
    void forwardsSavedRowThresholdIntoGenericEvaluatorVerdict() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        List<EvaluatorResultEnvelope> results = List.of(
                completed("CHECK_CLARITY", 75),
                completed("CHECK_BREVITY", 75)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(results);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation lower = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(70))
        );
        PersistedRowEvaluation higher = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(80))
        );

        assertThat(lower.decision().softScore().total())
                .isEqualByComparingTo(higher.decision().softScore().total());
        assertThat(lower.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(higher.decision().verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void applicableFailureWithoutAnyScoreCannotInheritSourcePass() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(
                unavailable("CHECK_CLARITY"),
                unavailable("CHECK_BREVITY")
        ));

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(0))
        );

        assertThat(source.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().softScore().total())
                .isEqualByComparingTo(source.decision().softScore().total());
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void usesFrozenNumericFormulaSnapshotForTheRowDecision() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID versionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
        );
        ScoreFormulaSnapshot formula = numericFormula(versionId);
        EvaluatorResultEnvelope evaluator = numericCompleted(
            "CHECK_QUALITY",
            versionId,
            "0.9"
        );
        var scoreSnapshot = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(evaluator)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(evaluator));
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("CHECK_QUALITY", 100),
                0,
                0,
                "SHOW",
                formula
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("90");
        assertThat(result.decision().softScore().definitionVersion())
            .isEqualTo(PushNumericScoringContracts.FORMULA_ENGINE_VERSION);
        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
    }

    @Test
    void coreEvaluatorFloorCannotBeDilutedByTheWeightedMean() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID coreVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000011"
        );
        UUID advisoryVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000012"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(
                evaluatorWeight(
                    "TOV_MESSAGE_SPECIFICITY",
                    coreVersionId,
                    1
                ),
                evaluatorWeight(
                    "TOV_USER_BENEFIT",
                    advisoryVersionId,
                    99
                )
            )
        );
        List<EvaluatorResultEnvelope> evaluators = List.of(
            numericCompleted(
                "TOV_MESSAGE_SPECIFICITY",
                coreVersionId,
                "0.74"
            ),
            numericCompleted(
                "TOV_USER_BENEFIT",
                advisoryVersionId,
                "1"
            )
        );
        var scoreSnapshot = PushNumericScoreFormulaEngine.calculate(
            formula,
            evaluators
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(evaluators);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of(
                    "TOV_MESSAGE_SPECIFICITY", 1,
                    "TOV_USER_BENEFIT", 99
                ),
                0,
                0,
                "SHOW",
                formula
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("99.74");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void advisoryScoreBelowCoreFloorRemainsFormulaOnly() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID versionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000021"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(evaluatorWeight("TOV_USER_BENEFIT", versionId, 100))
        );
        EvaluatorResultEnvelope evaluator = numericCompleted(
            "TOV_USER_BENEFIT",
            versionId,
            "0.74"
        );
        var scoreSnapshot = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(evaluator)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(evaluator));
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("TOV_USER_BENEFIT", 100),
                0,
                0,
                "SHOW",
                formula
            ))
        );

        assertThat(result.decision().verdict()).isEqualTo(Verdict.WARN);
        assertThat(result.decision().requiresHumanReview()).isFalse();
    }

    @Test
    void calibratedPartCoherenceFloorCannotBeDilutedByTheWeightedMean() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID coherenceVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000022"
        );
        UUID advisoryVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000023"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(
                evaluatorWeight(
                    "TOV_PART_COHERENCE",
                    coherenceVersionId,
                    1
                ),
                evaluatorWeight(
                    "TOV_USER_BENEFIT",
                    advisoryVersionId,
                    99
                )
            )
        );
        List<EvaluatorResultEnvelope> evaluators = List.of(
            numericCompleted(
                "TOV_PART_COHERENCE",
                coherenceVersionId,
                "0.35"
            ),
            numericCompleted(
                "TOV_USER_BENEFIT",
                advisoryVersionId,
                "1"
            )
        );
        var scoreSnapshot = PushNumericScoreFormulaEngine.calculate(
            formula,
            evaluators
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(evaluators);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of(
                    "TOV_PART_COHERENCE", 1,
                    "TOV_USER_BENEFIT", 99
                ),
                0,
                0,
                "SHOW",
                formula
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("99.35");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    private static ProfileRuntimeSnapshot profile(ProfileScorePolicy policy) {
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        when(profile.managed()).thenReturn(true);
        when(profile.scorePolicy()).thenReturn(policy);
        return profile;
    }

    private static ProfileScorePolicy policy(int rowThreshold) {
        return new ProfileScorePolicy(
                Map.of(
                        "CHECK_CLARITY", 1,
                        "CHECK_BREVITY", 1
                ),
                rowThreshold,
                75,
                "REVIEW"
        );
    }

    private static PersistedRowEvaluation source(
            PushEvaluationAggregator aggregator,
            UUID rowId
    ) {
        var initial = aggregator.aggregateRow(new RowInput(
                rowId,
                List.of(),
                scores(100),
                false
        ));
        return new PersistedRowEvaluation(
                rowId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                List.of(),
                initial,
                new RowDuplicateSignal(rowId, null, 1, null, 1),
                Instant.parse("2026-08-09T00:00:00Z")
        );
    }

    private static Map<String, BigDecimal> scores(int value) {
        BigDecimal score = BigDecimal.valueOf(value);
        return Map.of(
                PushSoftScoringAdapter.CLARITY, score,
                PushSoftScoringAdapter.BREVITY, score,
                PushSoftScoringAdapter.TITLE_BODY_CONSISTENCY, score,
                PushSoftScoringAdapter.TITLE_BODY_COMPLEMENTARITY, score,
                PushSoftScoringAdapter.LANGUAGE_STYLE, score
        );
    }

    private static EvaluatorResultEnvelope completed(
            String code,
            int score
    ) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.COMPLETED,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                "COMPLIANT",
                "RULE_COMPLIANT",
                BigDecimal.valueOf(score),
                null,
                null,
                "DECISION_ELIGIBLE"
        );
    }

    private static EvaluatorResultEnvelope unavailable(String code) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.UNAVAILABLE,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                null,
                "EVALUATOR_NOT_CALLED",
                null,
                null,
                null,
                "NOT_AVAILABLE"
        );
    }

    private static ScoreFormulaSnapshot numericFormula(UUID versionId) {
        return numericFormula(List.of(evaluatorWeight(
            "CHECK_QUALITY",
            versionId,
            100
        )));
    }

    private static ScoreFormulaSnapshot numericFormula(
        List<EvaluatorWeight> evaluatorWeights
    ) {
        ScoreFormulaDefinition definition = new ScoreFormulaDefinition(
            PushNumericScoringContracts.FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            evaluatorWeights,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(new DisplayBand(
                "ALL",
                "All scores",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-neutral"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1)
        );
        return new ScoreFormulaSnapshot(
            PushNumericScoringContracts.FORMULA_SNAPSHOT_VERSION,
            PushNumericScoringContracts.FORMULA_ENGINE_VERSION,
            definition,
            "f".repeat(64)
        );
    }

    private static EvaluatorWeight evaluatorWeight(
        String code,
        UUID versionId,
        int weight
    ) {
        return new EvaluatorWeight(code, versionId, "QUALITY", weight);
    }

    private static EvaluatorResultEnvelope numericCompleted(
        String code,
        UUID versionId,
        String score
    ) {
        BigDecimal raw = new BigDecimal(score);
        return new EvaluatorResultEnvelope(
            code,
            versionId,
            2,
            "d".repeat(64),
            "CONTENT_QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            EvaluatorResultStatus.COMPLETED,
            true,
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
            null,
            "EVALUATOR_SCORE_AVAILABLE",
            raw.multiply(BigDecimal.valueOf(100)),
            null,
            null,
            "DECISION_ELIGIBLE",
            raw,
            "Exact bounded reason",
            List.of(),
            "push-evaluator-score-scale-v1",
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            null,
            null,
            null,
            null
        );
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholdEvaluator =
                new MetricThresholdEvaluator();
        ScoringEngine engine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholdEvaluator),
                thresholdEvaluator,
                new VerdictResolver(
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(65),
                        BigDecimal.ZERO
                )
        );
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }
}
