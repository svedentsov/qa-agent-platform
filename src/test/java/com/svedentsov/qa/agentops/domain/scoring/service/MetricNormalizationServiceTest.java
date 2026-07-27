package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricNormalizationServiceTest {

    private final MetricNormalizationService service = new MetricNormalizationService();

    @Test
    void shouldNormalizeHigherIsBetterMetric() {
        BigDecimal score = service.normalize(
                BigDecimal.valueOf(0.75),
                null,
                BigDecimal.valueOf(0.90),
                BigDecimal.valueOf(0.60),
                MetricDirection.HIGHER_IS_BETTER
        );

        assertEquals(0, BigDecimal.valueOf(0.5000).compareTo(score));
    }

    @Test
    void shouldNormalizeLowerIsBetterMetric() {
        BigDecimal score = service.normalize(
                BigDecimal.valueOf(0.25),
                null,
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.50),
                MetricDirection.LOWER_IS_BETTER
        );

        assertEquals(0, BigDecimal.valueOf(0.6250).compareTo(score));
    }

    @Test
    void shouldClampMetricsOutsideThresholds() {
        BigDecimal perfect = service.normalize(
                BigDecimal.valueOf(0.95),
                null,
                BigDecimal.valueOf(0.90),
                BigDecimal.valueOf(0.60),
                MetricDirection.HIGHER_IS_BETTER
        );
        BigDecimal failed = service.normalize(
                BigDecimal.valueOf(0.55),
                null,
                BigDecimal.valueOf(0.90),
                BigDecimal.valueOf(0.60),
                MetricDirection.HIGHER_IS_BETTER
        );

        assertEquals(0, BigDecimal.ONE.compareTo(perfect));
        assertEquals(0, BigDecimal.ZERO.compareTo(failed));
    }

    @Test
    void shouldNormalizeDiscreteMetricsWithEqualTargetAndFailThresholds() {
        BigDecimal lowerIsBetterPass = service.normalize(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                MetricDirection.LOWER_IS_BETTER,
                "direct"
        );
        BigDecimal lowerIsBetterFail = service.normalize(
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                MetricDirection.LOWER_IS_BETTER,
                "direct"
        );
        BigDecimal higherIsBetterPass = service.normalize(
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ONE,
                MetricDirection.HIGHER_IS_BETTER,
                "direct"
        );
        BigDecimal higherIsBetterFail = service.normalize(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ONE,
                MetricDirection.HIGHER_IS_BETTER,
                "direct"
        );

        assertEquals(0, BigDecimal.ONE.compareTo(lowerIsBetterPass));
        assertEquals(0, BigDecimal.ZERO.compareTo(lowerIsBetterFail));
        assertEquals(0, BigDecimal.ONE.compareTo(higherIsBetterPass));
        assertEquals(0, BigDecimal.ZERO.compareTo(higherIsBetterFail));
    }

    @Test
    void shouldNormalizeWithCatalogMinMaxStrategy() {
        BigDecimal score = service.normalize(
                BigDecimal.valueOf(0.75),
                BigDecimal.valueOf(0.60),
                BigDecimal.valueOf(0.90),
                BigDecimal.valueOf(0.40),
                MetricDirection.HIGHER_IS_BETTER,
                "min_max"
        );

        assertEquals(0, BigDecimal.valueOf(0.5000).compareTo(score));
    }

    @Test
    void shouldNormalizeWithCatalogInverseStrategy() {
        BigDecimal score = service.normalize(
                BigDecimal.valueOf(0.25),
                BigDecimal.ZERO,
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.50),
                MetricDirection.LOWER_IS_BETTER,
                "min-max-inverse"
        );

        assertEquals(0, BigDecimal.valueOf(0.6250).compareTo(score));
    }

    @Test
    void shouldNormalizeWithLogStrategies() {
        BigDecimal logScore = service.normalize(
                BigDecimal.valueOf(2),
                BigDecimal.ZERO,
                BigDecimal.valueOf(9),
                BigDecimal.ZERO,
                MetricDirection.HIGHER_IS_BETTER,
                "log"
        );
        BigDecimal inverseLogScore = service.normalize(
                BigDecimal.valueOf(3),
                null,
                BigDecimal.ONE,
                BigDecimal.valueOf(9),
                MetricDirection.LOWER_IS_BETTER,
                "log_inverse"
        );

        assertEquals(0, BigDecimal.valueOf(0.4771).compareTo(logScore));
        assertEquals(0, BigDecimal.valueOf(0.8856).compareTo(inverseLogScore));
    }

    @Test
    void shouldNormalizeTargetRangeAndBooleanStrategies() {
        BigDecimal rangeScore = service.normalize(
                BigDecimal.valueOf(0.80),
                BigDecimal.valueOf(0.40),
                BigDecimal.valueOf(0.60),
                BigDecimal.ONE,
                MetricDirection.TARGET_RANGE,
                "target_range"
        );
        BigDecimal booleanScore = service.normalize(
                BigDecimal.ONE,
                null,
                null,
                null,
                MetricDirection.BOOLEAN_PASS,
                "boolean_pass"
        );

        assertEquals(0, BigDecimal.valueOf(0.5000).compareTo(rangeScore));
        assertEquals(0, BigDecimal.ONE.compareTo(booleanScore));
    }

    @Test
    void shouldFallbackToDirectionWhenStrategyIsUnknown() {
        BigDecimal score = service.normalize(
                BigDecimal.valueOf(0.75),
                null,
                BigDecimal.valueOf(0.90),
                BigDecimal.valueOf(0.60),
                MetricDirection.HIGHER_IS_BETTER,
                "legacy_custom"
        );

        assertEquals(0, BigDecimal.valueOf(0.5000).compareTo(score));
    }
}
