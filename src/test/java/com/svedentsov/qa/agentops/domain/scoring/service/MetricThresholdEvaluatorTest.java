package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricThresholdEvaluatorTest {

    private final MetricThresholdEvaluator evaluator = new MetricThresholdEvaluator();

    @Test
    void shouldDetectFailingHigherIsBetterMetric() {
        ScoringMetricRule rule = rule(MetricDirection.HIGHER_IS_BETTER, 0.80, 0.60);

        assertTrue(evaluator.isWarning(rule, BigDecimal.valueOf(0.75)));
        assertTrue(evaluator.isFailing(rule, BigDecimal.valueOf(0.55)));
        assertFalse(evaluator.isFailing(rule, BigDecimal.valueOf(0.85)));
    }

    @Test
    void shouldDetectFailingLowerIsBetterMetric() {
        ScoringMetricRule rule = rule(MetricDirection.LOWER_IS_BETTER, 0.20, 0.40);

        assertTrue(evaluator.isWarning(rule, BigDecimal.valueOf(0.25)));
        assertTrue(evaluator.isFailing(rule, BigDecimal.valueOf(0.45)));
        assertFalse(evaluator.isFailing(rule, BigDecimal.valueOf(0.10)));
    }

    @Test
    void shouldTreatMissingHardGateDataAsFailing() {
        ScoringMetricRule rule = rule(MetricDirection.HIGHER_IS_BETTER, 0.80, 0.60);

        assertTrue(evaluator.isFailing(rule, null));
        assertFalse(evaluator.isWarning(rule, null));
    }

    private ScoringMetricRule rule(MetricDirection direction, double warn, double fail) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(UUID.randomUUID())
                .metricCode("metric")
                .metricName("Metric")
                .groupCode("quality")
                .groupName("Quality")
                .direction(direction)
                .weightPercent(BigDecimal.TEN)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(BigDecimal.valueOf(warn))
                .failThreshold(BigDecimal.valueOf(fail))
                .aggregation("average")
                .hardGate(true)
                .sortOrder(1)
                .build();
    }
}
