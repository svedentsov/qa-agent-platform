package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only, input-only population and effective price lookup. No execution or budget commands. */
public interface PushEvaluatorForecastPort {
    record Source(UUID runId, UUID rowId, UUID originRowId, String contentHash, String campaignContext, boolean available) {
        @Override public String toString() { return "ForecastSource[runId=" + runId + ", rowId=" + rowId + "]"; }
    }
    record Population(UUID projectId, Instant asOf, long total, List<Source> rows) {
        public Population { rows = List.copyOf(rows); }
    }
    record Price(UUID versionId, String provider, String model, String currency,
                 BigDecimal inputPerMillion, BigDecimal outputPerMillion,
                 Instant effectiveFrom, Instant effectiveUntil) { }

    Mono<Population> population(UUID projectId, Instant from, Instant to, Instant asOf, int limit);
    Mono<Price> price(String provider, String model, String currency, Instant asOf);
}
