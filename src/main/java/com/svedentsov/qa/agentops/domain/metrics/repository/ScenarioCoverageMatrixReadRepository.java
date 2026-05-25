package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface ScenarioCoverageMatrixReadRepository {

    Flux<ScenarioRow> findScenarios(ScenarioCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, ScenarioDefaults defaults, int limit);

    Flux<RunActivityRow> findRunActivity(ScenarioCoverageMatrixQuery query, OffsetDateTime periodStart, OffsetDateTime periodEnd, int limit);

    Flux<SnapshotRow> findDailySnapshots(ScenarioCoverageMatrixQuery query, LocalDate startDate, LocalDate endDate, int limit);

    Flux<DetailedSnapshotRow> findDetailedDailySnapshots(ScenarioCoverageMatrixQuery query, LocalDate startDate, LocalDate endDate, int limit);

    record ScenarioRow(
            UUID scenarioId,
            String sourceType,
            UUID packageId,
            UUID generatedScenarioId,
            String packageCode,
            String packageName,
            String scenarioCode,
            String scenarioName,
            String description,
            String domainCode,
            String checkType,
            String scenarioType,
            String packageVersion,
            String agentName,
            String agentLevel,
            String agentGroup,
            String environment,
            UUID modelVersionId,
            Json agentLevels,
            Json tags,
            Json riskTags,
            Json checkedMetrics,
            int negativeVariantsCount,
            int edgeCasesCount,
            int duplicateCount,
            BigDecimal duplicateScore,
            int staleAfterDays,
            UUID lastRunId,
            OffsetDateTime lastRunAt,
            String lastStatus,
            String lastVerdict,
            BigDecimal lastScore,
            int runCount,
            int failedCount
    ) {
    }

    record RunActivityRow(
            UUID runId,
            String agentName,
            String agentLevel,
            String environment,
            String status,
            String verdict,
            OffsetDateTime startedAt
    ) {
        public LocalDate date() {
            return startedAt == null ? null : startedAt.toLocalDate();
        }
    }

    record SnapshotRow(
            LocalDate snapshotDate,
            int scenarioCount,
            BigDecimal coverage,
            int runsCount,
            int failedCount
    ) {
    }

    record DetailedSnapshotRow(
            LocalDate snapshotDate,
            String agentName,
            String agentLevel,
            String dimensionKey,
            int scenarioCount,
            BigDecimal coverage,
            int runsCount,
            int failedCount
    ) {
    }

    record ScenarioDefaults(
            int staleAfterDays,
            String checkType,
            String packageVersion,
            String generatedVersion,
            String generatedDomain
    ) {
    }
}
