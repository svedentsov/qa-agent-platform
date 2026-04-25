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
}
