package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.api.dto.request.SignalCoverageMatrixQuery;
import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface SignalCoverageMatrixReadRepository {

    Flux<RunRow> findRuns(SignalCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, int limit);

    Mono<RunRow> findRun(UUID runId);

    Flux<RuntimeSignalRow> findRuntimeSignals(UUID[] runIds);

    Flux<CatalogSignalRow> findCatalogSignals();

    record RunRow(
            UUID runId,
            UUID projectId,
            UUID scorecardId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String agentGroup,
            String environment,
            String profile,
            String status,
            Long durationMs,
            OffsetDateTime startedAt,
            Double costUsd,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            Integer retryCount,
            String verdict,
            Double baselineCostDeltaPercent,
            Json inputPayload,
            Json outputResult
    ) {
    }

    record RuntimeSignalRow(
            UUID runId,
            String signalCode,
            String signalType,
            OffsetDateTime observedAt,
            String qualityStatus,
            Json usedMetricCodes
    ) {
    }

    record CatalogSignalRow(
            String signalCode,
            String displayName,
            String category,
            String sourceCode,
            String sourceName,
            String qualityStatus,
            Long freshnessSeconds,
            OffsetDateTime lastSeenAt,
            UUID metricId,
            String metricCode,
            String metricName,
            Json metricProfiles
    ) {
    }
}
