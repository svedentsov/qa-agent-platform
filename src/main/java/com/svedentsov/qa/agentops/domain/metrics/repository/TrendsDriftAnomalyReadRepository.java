package com.svedentsov.qa.agentops.domain.metrics.repository;

import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface TrendsDriftAnomalyReadRepository {

    Flux<DriftAnomalyRow> findRelevantAnomalies(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String[] metricCodes,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    record DriftAnomalyRow(
            String anomalyId,
            String sourceType,
            String signalCode,
            String metricCode,
            String agentName,
            BigDecimal observedValue,
            BigDecimal baselineValue,
            BigDecimal zScore,
            BigDecimal driftScore,
            String severity,
            String status,
            OffsetDateTime firstDetectedAt,
            OffsetDateTime lastDetectedAt,
            OffsetDateTime resolvedAt,
            String relatedRunIdsJson,
            String channelsJson,
            String detectionModel,
            BigDecimal confidenceDeltaPct
    ) {
    }
}
