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
    void shouldAcceptSubHourGranularities() {
        for (String granularity : new String[]{"5m", "15m"}) {
            CostPerformanceQuery query = CostPerformanceQuery.builder()
                    .start(Instant.parse("2026-04-01T00:00:00Z"))
                    .end(Instant.parse("2026-04-01T01:00:00Z"))
                    .granularity(granularity)
                    .build();

            assertDoesNotThrow(() -> validator.validate(query));
        }
    }

    @Test
    void shouldAcceptPushQualityScopeAndRejectUnknownScopes() {
        CostPerformanceQuery valid = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-01T01:00:00Z"))
                .granularity("5m")
                .scope("push-quality")
                .build();
        CostPerformanceQuery invalid = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-01T01:00:00Z"))
                .granularity("5m")
                .scope("unknown")
                .build();

        assertDoesNotThrow(() -> validator.validate(valid));
        assertThrows(IllegalArgumentException.class, () -> validator.validate(invalid));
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
