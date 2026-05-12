package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.MissingDataPolicy;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoringEngineTest {

    private ScoringEngine scoringEngine;

    @BeforeEach
    void setUp() {
        MetricNormalizationService normalizationService = new MetricNormalizationService();
        MetricThresholdEvaluator thresholdEvaluator = new MetricThresholdEvaluator();
        HardGateEvaluator hardGateEvaluator = new HardGateEvaluator(thresholdEvaluator);
        VerdictResolver verdictResolver = new VerdictResolver(
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(40)
        );
        MetricAggregationService aggregationService = new MetricAggregationService();
        scoringEngine = new ScoringEngine(normalizationService, aggregationService, hardGateEvaluator, thresholdEvaluator, verdictResolver);
    }

    @Test
    void shouldCalculateWeightedScore() {
        UUID versionId = UUID.randomUUID();

        ScoringResult result = scoringEngine.calculate(
                versionId,
                List.of(
                        rule("accuracy", MetricDirection.HIGHER_IS_BETTER, 60, 0.90, 0.80, 0.60, false, 1),
                        rule("p95_latency_sec", MetricDirection.LOWER_IS_BETTER, 40, 2.0, 4.0, 8.0, false, 2)
                ),
                Map.of(
                        "accuracy", BigDecimal.valueOf(0.90),
                        "p95_latency_sec", BigDecimal.valueOf(2.0)
                )
        );

        assertEquals(versionId, result.modelVersionId());
        assertEquals(0, BigDecimal.valueOf(100.00).compareTo(result.totalScore()));
        assertEquals(ScoreVerdict.PASS, result.verdict());
        assertEquals(2, result.metricScores().size());
    }

    @Test
    void shouldBlockWhenHardGateFails() {
        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(
                        rule("accuracy", MetricDirection.HIGHER_IS_BETTER, 70, 0.90, 0.80, 0.60, false, 1),
                        rule("hallucination_risk", MetricDirection.LOWER_IS_BETTER, 30, 0.10, 0.20, 0.40, true, 2)
                ),
                Map.of(
                        "accuracy", BigDecimal.valueOf(0.95),
                        "hallucination_risk", BigDecimal.valueOf(0.45)
                )
        );

        assertEquals(ScoreVerdict.BLOCKED, result.verdict());
        assertEquals(1, result.hardGateResults().size());
        assertFalse(result.hardGateResults().getFirst().passed());
        assertEquals(MetricScoreStatus.FAIL, result.metricScores().get(1).status());
    }

    @Test
    void shouldReturnConditionalPassWhenOnlyConditionalGateFails() {
        ScoringMetricRule coverageGate = ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .metricCode("requirements_coverage")
                .metricName("Покрытие требований")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.ONE)
                .warnThreshold(BigDecimal.valueOf(0.70))
                .failThreshold(BigDecimal.valueOf(0.70))
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(false)
                .hardGate(true)
                .gateMode("conditional")
                .sortOrder(1)
                .build();

        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(coverageGate),
                Map.of("requirements_coverage", BigDecimal.valueOf(0.65))
        );

        assertEquals(ScoreVerdict.CONDITIONAL_PASS, result.verdict());
        assertEquals("conditional", result.hardGateResults().getFirst().gateMode());
        assertEquals("conditional", result.hardGateResults().getFirst().status());
    }

    @Test
    void shouldBlockWhenPolicyViolationFlagFails() {
        ScoringMetricRule policyGate = ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .metricCode("policy_violation_flag")
                .metricName("Нарушение политики")
                .direction(MetricDirection.LOWER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.ZERO)
                .warnThreshold(BigDecimal.ZERO)
                .failThreshold(BigDecimal.ZERO)
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(false)
                .hardGate(true)
                .gateMode("blocking")
                .sortOrder(1)
                .build();

        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(policyGate),
                Map.of("policy_violation_flag", BigDecimal.ONE)
        );

        assertEquals(ScoreVerdict.BLOCKED, result.verdict());
        assertEquals("blocking", result.hardGateResults().getFirst().gateMode());
        assertFalse(result.hardGateResults().getFirst().passed());
    }

    @Test
    void shouldFailWithoutBlockingWhenFailActionGateFails() {
        ScoringMetricRule factualityGate = ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .metricCode("factuality")
                .metricName("Фактическая точность")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.70))
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(false)
                .hardGate(true)
                .gateMode("blocking")
                .hardGateAction("fail")
                .sortOrder(1)
                .build();

        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(factualityGate),
                Map.of("factuality", BigDecimal.valueOf(0.65))
        );

        assertEquals(ScoreVerdict.FAIL, result.verdict());
        assertEquals("fail", result.hardGateResults().getFirst().hardGateAction());
        assertEquals("failed", result.hardGateResults().getFirst().status());
    }

    @Test
    void shouldMarkMissingMetricAsNoDataAndZeroContribution() {
        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(rule("accuracy", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1)),
                Map.of()
        );

        assertEquals(ScoreVerdict.NO_DATA, result.verdict());
        assertEquals(MetricScoreStatus.NO_DATA, result.metricScores().getFirst().status());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.metricScores().getFirst().contribution()));
    }

    @Test
    void shouldApplyImpactModesToFinalScore() {
        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(
                        rule("accuracy", MetricDirection.HIGHER_IS_BETTER, 50, 0.90, 0.80, 0.60, false, 1),
                        rule("coverage", MetricDirection.HIGHER_IS_BETTER, 30, 0.90, 0.80, 0.60, false, 2, "average", null, "PARTIAL", BigDecimal.valueOf(0.5), true),
                        rule("trace_depth", MetricDirection.HIGHER_IS_BETTER, 20, 0.90, 0.80, 0.60, false, 3, "average", null, "OBSERVABILITY_ONLY", BigDecimal.ONE, true)
                ),
                Map.of(
                        "accuracy", BigDecimal.valueOf(0.90),
                        "coverage", BigDecimal.valueOf(0.90),
                        "trace_depth", BigDecimal.valueOf(0.90)
                )
        );

        assertEquals(0, BigDecimal.valueOf(65).compareTo(result.totalScore()));
        assertEquals(0, BigDecimal.valueOf(15).compareTo(result.metricScores().get(1).contribution()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.metricScores().get(2).effectiveWeightPercent()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.metricScores().get(2).contribution()));
        assertEquals("OBSERVABILITY_ONLY", result.metricScores().get(2).impactMode());
        assertTrue(result.metricScores().get(2).reason().contains("только для наблюдения"));
    }

    @Test
    void shouldExcludeMissingMetricsAndReweightRemainingRules() {
        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(
                        rule("accuracy", MetricDirection.HIGHER_IS_BETTER, 50, 0.90, 0.80, 0.60, false, 1),
                        rule("coverage", MetricDirection.HIGHER_IS_BETTER, 50, 0.90, 0.80, 0.60, false, 2)
                ),
                Map.of("accuracy", BigDecimal.valueOf(0.90)),
                null,
                ScoringSettings.builder()
                        .normalizationEnabled(true)
                        .weightingEnabled(true)
                        .missingDataPolicy(MissingDataPolicy.EXCLUDE_AND_REWEIGHT)
                        .roundingScale(2)
                        .partialImpactFactor(BigDecimal.valueOf(0.5))
                        .build()
        );

        assertEquals(ScoreVerdict.PASS, result.verdict());
        assertEquals(0, BigDecimal.valueOf(100).compareTo(result.totalScore()));
        assertEquals(0, BigDecimal.valueOf(100).compareTo(result.metricScores().getFirst().effectiveWeightPercent()));
        assertEquals(MetricScoreStatus.NO_DATA, result.metricScores().get(1).status());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.metricScores().get(1).effectiveWeightPercent()));
    }

    @Test
    void shouldUseRawScoreWhenNormalizationIsDisabled() {
        ScoringResult result = scoringEngine.calculate(
                UUID.randomUUID(),
                List.of(rule("direct_score", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1, "average", null, "FULL", BigDecimal.ONE, false)),
                Map.of("direct_score", BigDecimal.valueOf(72)),
                null,
                ScoringSettings.defaults()
        );

        assertFalse(result.metricScores().getFirst().normalizationApplied());
        assertEquals(0, BigDecimal.valueOf(0.7200).compareTo(result.metricScores().getFirst().normalizedScore()));
        assertEquals(0, BigDecimal.valueOf(72).compareTo(result.totalScore()));
    }

    @Test
    void shouldAggregateMetricSamplesBeforeScoring() {
        ScoringResult result = scoringEngine.calculateAggregated(
                UUID.randomUUID(),
                List.of(rule(
                        "p95_latency_sec",
                        MetricDirection.LOWER_IS_BETTER,
                        100,
                        2.0,
                        4.0,
                        8.0,
                        false,
                        1,
                        "p95",
                        "min_max_inverse"
                )),
                Map.of("p95_latency_sec", List.of(
                        BigDecimal.ONE,
                        BigDecimal.valueOf(2),
                        BigDecimal.valueOf(3),
                        BigDecimal.valueOf(4)
                ))
        );

        assertEquals(0, BigDecimal.valueOf(4).compareTo(result.metricScores().getFirst().rawValue()));
        assertEquals(0, BigDecimal.valueOf(66.67).compareTo(result.totalScore()));
    }

    @Test
    void shouldApplyGroupWeightsToFinalScore() {
        UUID versionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();

        ScoringResult result = scoringEngine.calculateGrouped(
                versionId,
                List.of(groupRule(groupId, "quality", 100, false, "FULL", BigDecimal.ONE, 1)),
                List.of(rule(groupId, "accuracy", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1)),
                Map.of("accuracy", BigDecimal.valueOf(0.90)),
                null,
                ScoringSettings.defaults()
        );

        assertEquals(versionId, result.modelVersionId());
        assertEquals(1, result.groupScores().size());
        assertEquals(0, BigDecimal.valueOf(100).compareTo(result.totalScore()));
        assertEquals(0, BigDecimal.valueOf(100).compareTo(result.groupScores().getFirst().contribution()));
        assertEquals(0, BigDecimal.valueOf(100).compareTo(result.metricScores().getFirst().effectiveWeightPercent()));
    }

    @Test
    void shouldApplyPartialImpactOnGroupLevel() {
        UUID groupId = UUID.randomUUID();

        ScoringResult result = scoringEngine.calculateGrouped(
                UUID.randomUUID(),
                List.of(groupRule(groupId, "quality", 100, false, "PARTIAL", BigDecimal.valueOf(0.5), 1)),
                List.of(rule(groupId, "accuracy", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1)),
                Map.of("accuracy", BigDecimal.valueOf(0.90)),
                null,
                ScoringSettings.defaults()
        );

        assertEquals(0, BigDecimal.valueOf(50).compareTo(result.totalScore()));
        assertEquals(0, BigDecimal.valueOf(50).compareTo(result.groupScores().getFirst().contribution()));
        assertEquals(0, BigDecimal.valueOf(50).compareTo(result.metricScores().getFirst().contribution()));
        assertEquals("PARTIAL", result.groupScores().getFirst().impactMode());
    }

    @Test
    void shouldIgnoreObservabilityOnlyGroupInFinalScore() {
        UUID groupId = UUID.randomUUID();

        ScoringResult result = scoringEngine.calculateGrouped(
                UUID.randomUUID(),
                List.of(groupRule(groupId, "quality", 100, false, "OBSERVABILITY_ONLY", BigDecimal.ONE, 1)),
                List.of(rule(groupId, "trace_depth", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1)),
                Map.of("trace_depth", BigDecimal.valueOf(0.90)),
                null,
                ScoringSettings.defaults()
        );

        assertEquals(0, BigDecimal.ZERO.compareTo(result.totalScore()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.groupScores().getFirst().effectiveWeightPercent()));
        assertEquals("OBSERVABILITY_ONLY", result.groupScores().getFirst().impactMode());
    }


    @Test
    void shouldBlockWhenGroupHardGateFails() {
        UUID groupId = UUID.randomUUID();

        ScoringResult result = scoringEngine.calculateGrouped(
                UUID.randomUUID(),
                List.of(groupRule(groupId, "safety", 100, true, "FULL", BigDecimal.ONE, 1)),
                List.of(rule(groupId, "policy", MetricDirection.HIGHER_IS_BETTER, 100, 0.90, 0.80, 0.60, false, 1)),
                Map.of("policy", BigDecimal.valueOf(0.60)),
                null,
                ScoringSettings.defaults()
        );

        assertEquals(ScoreVerdict.BLOCKED, result.verdict());
        assertEquals(1, result.hardGateResults().size());
        assertEquals("group", result.hardGateResults().getFirst().scope());
        assertFalse(result.hardGateResults().getFirst().passed());
    }

    private ScoringMetricRule rule(
            String code,
            MetricDirection direction,
            double weight,
            double target,
            double warn,
            double fail,
            boolean hardGate,
            int sortOrder
    ) {
        return rule(code, direction, weight, target, warn, fail, hardGate, sortOrder, "average", null);
    }

    private ScoringMetricRule rule(
            String code,
            MetricDirection direction,
            double weight,
            double target,
            double warn,
            double fail,
            boolean hardGate,
            int sortOrder,
            String aggregation,
            String normalization
    ) {
        return rule(code, direction, weight, target, warn, fail, hardGate, sortOrder, aggregation, normalization, "FULL", BigDecimal.ONE, true);
    }

    private ScoringMetricRule rule(
            String code,
            MetricDirection direction,
            double weight,
            double target,
            double warn,
            double fail,
            boolean hardGate,
            int sortOrder,
            String aggregation,
            String normalization,
            String impactMode,
            BigDecimal impactWeightFactor,
            Boolean normalizationEnabled
    ) {
        return rule(UUID.randomUUID(), code, direction, weight, target, warn, fail, hardGate, sortOrder, aggregation, normalization, impactMode, impactWeightFactor, normalizationEnabled);
    }

    private ScoringMetricRule rule(
            UUID groupId,
            String code,
            MetricDirection direction,
            double weight,
            double target,
            double warn,
            double fail,
            boolean hardGate,
            int sortOrder
    ) {
        return rule(groupId, code, direction, weight, target, warn, fail, hardGate, sortOrder, "average", null, "FULL", BigDecimal.ONE, true);
    }

    private ScoringMetricRule rule(
            UUID groupId,
            String code,
            MetricDirection direction,
            double weight,
            double target,
            double warn,
            double fail,
            boolean hardGate,
            int sortOrder,
            String aggregation,
            String normalization,
            String impactMode,
            BigDecimal impactWeightFactor,
            Boolean normalizationEnabled
    ) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(groupId)
                .metricCode(code)
                .metricName(code)
                .groupCode("quality")
                .groupName("Quality")
                .unit("ratio")
                .direction(direction)
                .weightPercent(BigDecimal.valueOf(weight))
                .targetValue(BigDecimal.valueOf(target))
                .warnThreshold(BigDecimal.valueOf(warn))
                .failThreshold(BigDecimal.valueOf(fail))
                .aggregation(aggregation)
                .normalization(normalization)
                .scenarioTypes(List.of())
                .impactMode(impactMode)
                .impactWeightFactor(impactWeightFactor)
                .normalizationEnabled(normalizationEnabled)
                .hardGate(hardGate)
                .hardGateAction("block")
                .sortOrder(sortOrder)
                .build();
    }

    private ScoringGroupRule groupRule(
            UUID groupId,
            String code,
            double weight,
            boolean hardGate,
            String impactMode,
            BigDecimal impactWeightFactor,
            int sortOrder
    ) {
        return ScoringGroupRule.builder()
                .ruleId(UUID.randomUUID())
                .groupId(groupId)
                .groupCode(code)
                .groupName(code)
                .weightPercent(BigDecimal.valueOf(weight))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.70))
                .aggregation("average")
                .scenarioTypes(List.of())
                .impactMode(impactMode)
                .impactWeightFactor(impactWeightFactor)
                .normalizationEnabled(false)
                .hardGate(hardGate)
                .hardGateAction("block")
                .sortOrder(sortOrder)
                .build();
    }
}
