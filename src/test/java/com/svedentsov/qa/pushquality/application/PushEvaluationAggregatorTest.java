package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationResult;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .PromptBindingStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationAggregatorTest {

    private PushEvaluationAggregator aggregator;

    @BeforeEach
    void setUp() {
        MetricThresholdEvaluator thresholdEvaluator = new MetricThresholdEvaluator();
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
        aggregator = new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }

    @Test
    void computesVersionedWeightedScoreAndAllFourRowVerdicts() {
        UUID rowId = UUID.randomUUID();

        var pass = aggregator.aggregateRow(input(rowId, List.of(), scores(100)));
        var warningByScore = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(),
                scores(79)
        ));
        var warningByFinding = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.MEDIUM, false, false)),
                scores(100)
        ));
        var review = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.HIGH, false, true)),
                scores(100)
        ));

        assertThat(pass.softScore().total()).isEqualByComparingTo("100.000");
        assertThat(pass.verdict()).isEqualTo(Verdict.PASS);
        assertThat(warningByScore.softScore().total()).isEqualByComparingTo("79.000");
        assertThat(warningByScore.verdict()).isEqualTo(Verdict.WARN);
        assertThat(warningByFinding.verdict()).isEqualTo(Verdict.WARN);
        assertThat(review.verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(review.requiresHumanReview()).isTrue();
    }

    @Test
    void deterministicCriticalHardGateBlocksEvenWithPerfectScore() {
        var blocked = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, true, false)),
                scores(100)
        ));

        assertThat(blocked.softScore().total()).isEqualByComparingTo("100.000");
        assertThat(blocked.verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(blocked.deterministicHardGateCount()).isEqualTo(1);
    }

    @Test
    void rejectsHardGateWithoutCriticalSeverity() {
        assertThatThrownBy(() -> aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.HIGH, true, false)),
                scores(100)
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CRITICAL");

        assertThatThrownBy(() -> aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, false, false)),
                scores(100)
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CRITICAL");
    }

    @Test
    void worstRowWinsAndAverageScoreCannotOverrideBatchBlock() {
        var pass = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(),
                scores(100)
        ));
        var block = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, true, false)),
                scores(100)
        ));

        var batch = aggregator.aggregateBatch(new BatchInput(
                List.of(
                        new BatchRow(
                                pass.rowId(),
                                pass.softScore().total(),
                                pass.verdict()
                        ),
                        new BatchRow(
                                block.rowId(),
                                block.softScore().total(),
                                block.verdict()
                        )
                ),
                0
        ));

        assertThat(batch.totalScore()).isEqualByComparingTo("100.000");
        assertThat(batch.verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(batch.blockedRows()).isEqualTo(1);
    }

    @Test
    void partialCoverageCannotBeBetterThanReview() {
        var batch = aggregator.aggregateBatch(new BatchInput(
                List.of(new BatchRow(
                        UUID.randomUUID(),
                        BigDecimal.valueOf(100),
                        Verdict.PASS
                )),
                1
        ));

        assertThat(batch.verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void rejectsRowsWithUncalculatedSoftDimensions() {
        assertThatThrownBy(() -> aggregator.aggregateRow(new RowInput(
                UUID.randomUUID(),
                List.of(),
                Map.of(),
                true
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all Push Quality soft dimensions");
    }

    @Test
    void managedProfileUsesConfiguredWeightsAndReweightsUnavailableChecks() {
        EnumMap<SemanticTaskType, Integer> weights =
                new EnumMap<>(SemanticTaskType.class);
        weights.put(SemanticTaskType.CLAIM_EXTRACT, 50);
        weights.put(SemanticTaskType.LANGUAGE_RELATION_EVALUATE, 20);
        weights.put(SemanticTaskType.TONE_SAFETY_CLASSIFY, 10);
        weights.put(SemanticTaskType.FINDING_VERIFY, 10);
        weights.put(SemanticTaskType.REMEDIATION_PLAN, 10);
        ProfileScorePolicy policy = new ProfileScorePolicy(
                weights,
                70,
                75,
                "REVIEW"
        );
        List<ProfileEvaluationResult> evaluations = List.of(
                calculated(
                        "claims",
                        SemanticTaskType.CLAIM_EXTRACT,
                        20,
                        50
                ),
                calculated(
                        "language",
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        100,
                        20
                ),
                unavailable(
                        "tone",
                        SemanticTaskType.TONE_SAFETY_CLASSIFY,
                        10
                ),
                unavailable(
                        "verification",
                        SemanticTaskType.FINDING_VERIFY,
                        10
                ),
                unavailable(
                        "remediation",
                        SemanticTaskType.REMEDIATION_PLAN,
                        10
                )
        );

        var decision = aggregator.aggregateProfileRow(
                new RowInput(
                        UUID.randomUUID(),
                        List.of(),
                        Map.of(),
                        false
                ),
                evaluations,
                policy
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo("42.857");
        assertThat(decision.softScore().dimensions())
                .containsOnlyKeys("claims", "language");
        assertThat(decision.verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void profileBatchThresholdCanRequireReview() {
        var batch = aggregator.aggregateBatch(
                new BatchInput(
                        List.of(new BatchRow(
                                UUID.randomUUID(),
                                BigDecimal.valueOf(74),
                                Verdict.PASS
                        )),
                        0
                ),
                75
        );

        assertThat(batch.totalScore()).isEqualByComparingTo("74.000");
        assertThat(batch.verdict()).isEqualTo(Verdict.REVIEW);
    }

    private static RowInput input(
            UUID rowId,
            List<RuleFinding> findings,
            Map<String, BigDecimal> scores
    ) {
        return new RowInput(rowId, findings, scores, false);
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

    private static RuleFinding finding(
            Severity severity,
            boolean hardGate,
            boolean requiresReview
    ) {
        return new RuleFinding(
                "TEST_FINDING",
                "test-rule-v1",
                severity,
                hardGate,
                requiresReview,
                List.of(new RuleEvidence(
                        ContentField.ROW,
                        0,
                        0,
                        "a".repeat(64)
                )),
                "REVIEW_CONTENT",
                Map.of()
        );
    }

    private static ProfileEvaluationResult calculated(
            String code,
            SemanticTaskType taskType,
            int score,
            int weight
    ) {
        return new ProfileEvaluationResult(
                code,
                taskType,
                ProfileEvaluationStatus.CALCULATED,
                BigDecimal.valueOf(score),
                weight,
                BigDecimal.valueOf(weight),
                BigDecimal.valueOf(score)
                        .multiply(BigDecimal.valueOf(weight))
                        .movePointLeft(2),
                0,
                0,
                "TEST_FORMULA",
                "TEST_EXPLANATION",
                "built-in:test-v1",
                "a".repeat(64),
                "built-in:test-v1",
                "a".repeat(64),
                PromptBindingStatus.MATCH
        );
    }

    private static ProfileEvaluationResult unavailable(
            String code,
            SemanticTaskType taskType,
            int weight
    ) {
        return new ProfileEvaluationResult(
                code,
                taskType,
                ProfileEvaluationStatus.UNAVAILABLE,
                null,
                weight,
                null,
                null,
                0,
                0,
                "TEST_FORMULA",
                "TEST_UNAVAILABLE",
                "built-in:test-v1",
                "a".repeat(64),
                "built-in:test-v1",
                "a".repeat(64),
                PromptBindingStatus.MATCH
        );
    }
}
