package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ScoringEngineTest {

    private ScoringEngine scoringEngine;

    @BeforeEach
    void setUp() {
        MetricNormalizationService normalizationService = new MetricNormalizationService();
        MetricThresholdEvaluator thresholdEvaluator = new MetricThresholdEvaluator();
        HardGateEvaluator hardGateEvaluator = new HardGateEvaluator(thresholdEvaluator);
        VerdictResolver verdictResolver = new VerdictResolver();
        scoringEngine = new ScoringEngine(normalizationService, hardGateEvaluator, thresholdEvaluator, verdictResolver);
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
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(UUID.randomUUID())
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
                .aggregation("average")
                .hardGate(hardGate)
                .sortOrder(sortOrder)
                .build();
    }
}
