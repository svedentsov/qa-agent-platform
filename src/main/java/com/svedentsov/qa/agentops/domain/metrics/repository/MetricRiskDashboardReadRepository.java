package com.svedentsov.qa.agentops.domain.metrics.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface MetricRiskDashboardReadRepository {

    Flux<MetricResultRow> findMetricResults(
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<SourceSignalRow> findSourceSignals(String metricCode);

    record MetricResultRow(
            UUID metricResultId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            UUID runId,
            String agentName,
            String agentLevel,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal contribution,
            String status,
            boolean hardGate,
            String collectorType,
            BigDecimal sourceConfidence,
            String missingDataReason,
            Json provenance,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            OffsetDateTime calculatedAt,
            OffsetDateTime runStartedAt,
            String verdict,
            String environment,
            String scenarioPackageCode,
            String scenarioPackageName,
            String scenarioName,
            String modelName,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            Json inputPayload,
            Json outputResult
    ) {
    }

    record SourceSignalRow(
            UUID signalId,
            String code,
            String displayName,
            String signalType,
            String sourceCode,
            String sourceName,
            String sourceType,
            String owner,
            String role,
            BigDecimal confidence,
            String qualityStatus,
            Long freshnessSeconds,
            BigDecimal missingRate,
            OffsetDateTime lastSeenAt
    ) {
    }
}
