package com.svedentsov.qa.agentops.application.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalAnomalyDetectionServiceTest {

    private final SignalAnomalyDetectionService service = new SignalAnomalyDetectionService();

    @Test
    void shouldDetectCriticalSpikeForLowerIsBetterSignal() {
        List<SignalAnomalyDetectionService.SignalSample> baseline = List.of(
                sample(0, "1.00"),
                sample(1, "1.02"),
                sample(2, "0.98"),
                sample(3, "1.01"),
                sample(4, "0.99")
        );
        List<SignalAnomalyDetectionService.SignalSample> current = List.of(
                sample(10, "1.03"),
                sample(11, "1.04"),
                sample(12, "4.50")
        );

        SignalAnomalyDetectionService.SignalDetectionResult result = service.detect(
                "latency_ms",
                "Задержка",
                "ms",
                "lower_is_better",
                current,
                baseline
        );

        assertEquals("critical", result.severity());
        assertEquals("active", result.status());
        assertFalse(result.windows().isEmpty());
        assertTrue(result.zScore().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void shouldDetectCriticalDropForHigherIsBetterSignalWithNegativeZScore() {
        List<SignalAnomalyDetectionService.SignalSample> baseline = List.of(
                sample(0, "0.91"),
                sample(1, "0.90"),
                sample(2, "0.92"),
                sample(3, "0.89"),
                sample(4, "0.90")
        );
        List<SignalAnomalyDetectionService.SignalSample> current = List.of(
                sample(10, "0.88"),
                sample(11, "0.87"),
                sample(12, "0.40")
        );

        SignalAnomalyDetectionService.SignalDetectionResult result = service.detect(
                "citation_coverage_pct",
                "Покрытие цитатами",
                "ratio",
                "higher_is_better",
                current,
                baseline
        );

        assertEquals("critical", result.severity());
        assertEquals("active", result.status());
        assertTrue(result.zScore().compareTo(BigDecimal.ZERO) < 0);
    }

    @Test
    void shouldReturnInsufficientDataWhenBaselineAndCurrentAreTooSmall() {
        SignalAnomalyDetectionService.SignalDetectionResult result = service.detect(
                "hallucination_rate",
                "Частота галлюцинаций",
                "ratio",
                "lower_is_better",
                List.of(sample(1, "0.12")),
                List.of(sample(0, "0.03"))
        );

        assertEquals("insufficient_data", result.status());
        assertEquals("none", result.severity());
        assertTrue(result.windows().isEmpty());
    }

    private SignalAnomalyDetectionService.SignalSample sample(int hour, String value) {
        return new SignalAnomalyDetectionService.SignalSample(
                OffsetDateTime.of(2026, 5, 7, hour, 0, 0, 0, ZoneOffset.UTC),
                new BigDecimal(value),
                UUID.randomUUID()
        );
    }
}
