package com.svedentsov.qa.agentops.application.query;

import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CostPerformanceQueryValidatorTest {

    private final CostPerformanceQueryValidator validator = new CostPerformanceQueryValidator();

    @Test
    void shouldValidateCorrectQuery() {
        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-08T00:00:00Z"))
                .compareStart(Instant.parse("2026-03-24T00:00:00Z"))
                .compareEnd(Instant.parse("2026-04-01T00:00:00Z"))
                .granularity("day")
                .build();

        assertDoesNotThrow(() -> validator.validate(query));
    }

    @Test
    void shouldFailWhenGranularityIsInvalid() {
        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-08T00:00:00Z"))
                .granularity("month")
                .build();

        assertThrows(IllegalArgumentException.class, () -> validator.validate(query));
    }

    @Test
    void shouldFailWhenComparePeriodPartiallySpecified() {
        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-08T00:00:00Z"))
                .compareStart(Instant.parse("2026-03-24T00:00:00Z"))
                .granularity("day")
                .build();

        assertThrows(IllegalArgumentException.class, () -> validator.validate(query));
    }
}
