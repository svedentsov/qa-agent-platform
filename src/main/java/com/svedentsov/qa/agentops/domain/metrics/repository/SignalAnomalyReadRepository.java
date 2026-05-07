package com.svedentsov.qa.agentops.domain.metrics.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface SignalAnomalyReadRepository {

    Flux<SignalValueRow> findSignalValues(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String signalCode,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    record SignalValueRow(
            UUID signalValueId,
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String signalCode,
            String signalDisplayName,
            String signalType,
            BigDecimal numericValue,
            String unit,
            String source,
            String qualityStatus,
            Json usedMetricCodes,
            Json catalogMetricCodes,
            OffsetDateTime observedAt,
            OffsetDateTime runStartedAt,
            BigDecimal runScore,
            String verdict
    ) {
    }
}
