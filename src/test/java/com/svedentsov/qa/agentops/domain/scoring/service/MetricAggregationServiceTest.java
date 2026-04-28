package com.svedentsov.qa.agentops.domain.scoring.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MetricAggregationServiceTest {

    private final MetricAggregationService service = new MetricAggregationService();

    @Test
    void shouldAverageValuesAndIgnoreNulls() {
        BigDecimal result = service.aggregate(Arrays.asList(
                BigDecimal.ONE,
                null,
                BigDecimal.valueOf(2),
                BigDecimal.valueOf(3)
        ), "average");

        assertEquals(0, BigDecimal.valueOf(2.0000).compareTo(result));
    }

    @Test
    void shouldAggregateMinMaxAndSum() {
        List<BigDecimal> values = List.of(
                BigDecimal.valueOf(4),
                BigDecimal.valueOf(1),
                BigDecimal.valueOf(3)
        );

        assertEquals(0, BigDecimal.ONE.compareTo(service.aggregate(values, "min")));
        assertEquals(0, BigDecimal.valueOf(4).compareTo(service.aggregate(values, "max")));
        assertEquals(0, BigDecimal.valueOf(8).compareTo(service.aggregate(values, "sum")));
    }

    @Test
    void shouldAggregatePercentilesByNearestRank() {
        List<BigDecimal> values = List.of(
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(200),
                BigDecimal.valueOf(300),
                BigDecimal.valueOf(400),
                BigDecimal.valueOf(500)
        );

        assertEquals(0, BigDecimal.valueOf(300).compareTo(service.aggregate(values, "p50")));
        assertEquals(0, BigDecimal.valueOf(500).compareTo(service.aggregate(values, "p95")));
        assertEquals(0, BigDecimal.valueOf(500).compareTo(service.aggregate(values, "p99")));
    }

    @Test
    void shouldReturnNullWhenNoValuesAreAvailable() {
        assertNull(service.aggregate(null, "average"));
        assertNull(service.aggregate(List.of(), "average"));
    }

    @Test
    void shouldFallbackUnknownAggregationToAverage() {
        BigDecimal result = service.aggregate(List.of(BigDecimal.ONE, BigDecimal.valueOf(3)), "custom");

        assertEquals(0, BigDecimal.valueOf(2.0000).compareTo(result));
    }
}
