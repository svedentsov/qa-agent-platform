package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface ScenarioLibraryReadRepository {

    Flux<PackageRow> findPackages(Query query);

    Mono<PackageRow> findPackage(UUID packageId);

    Flux<ScenarioRow> findScenarios(UUID packageId);

    Flux<TrendPoint> findTrend(UUID packageId, int days);

    Flux<ScoreBucket> findScoreDistribution(UUID packageId, int days);

    Flux<RecentFailure> findRecentFailures(UUID packageId, int limit);

    Mono<BaselineSnapshot> findBaseline(UUID packageId, UUID baselineRunId, UUID baselineScorecardId);

    Flux<ComparablePackageRow> findComparablePackages(UUID packageId, int limit);

    record Query(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String queryText,
            String agentLevel,
            String agentType,
            String domain,
            String checkType,
            String status,
            String owner,
            String sort,
            String direction,
            int limit,
            int offset
    ) {
    }

    record PackageRow(
            UUID id,
            String code,
            String name,
            String description,
            String domainCode,
            String icon,
            String color,
            String checkType,
            String agentType,
            String owner,
            String lifecycleStatus,
            String approvalStatus,
            String version,
            UUID baselineRunId,
            UUID baselineScorecardId,
            Json datasetRefs,
            Json tags,
            Json agentLevels,
            String qualityGateProfileCode,
            Json attentionPolicy,
            int reviewSlaHours,
            int staleAfterDays,
            String approvalReasonCode,
            Json qualityGateProposal,
            String approvalRequestedBy,
            OffsetDateTime approvalRequestedAt,
            String approvedBy,
            OffsetDateTime approvedAt,
            int scenarioCount,
            int executedScenarioCount30d,
            int runs30d,
            int passed30d,
            int failed30d,
            BigDecimal averageScore30d,
            int previousExecutedScenarioCount30d,
            int previousRuns30d,
            int previousFailed30d,
            BigDecimal previousAverageScore30d,
            UUID lastRunId,
            UUID lastScorecardId,
            String lastRunStatus,
            String lastVerdict,
            BigDecimal lastScore,
            OffsetDateTime lastRunAt,
            String lastAgentName,
            String lastAgentLevel,
            String lastEnvironment,
            String lastModelName
    ) {
    }

    record ScenarioRow(
            UUID id,
            String code,
            String name,
            String description,
            String locale,
            Json riskTags,
            String lastStatus,
            BigDecimal lastScore,
            String lastVerdict,
            String riskLevel,
            OffsetDateTime lastRunAt,
            UUID lastRunId,
            int runCount30d,
            int failedCount30d,
            BigDecimal failureRate30d
    ) {
    }

    record TrendPoint(
            LocalDate date,
            BigDecimal averageScore,
            BigDecimal passRate,
            int runCount
    ) {
    }

    record ScoreBucket(
            String code,
            String label,
            String color,
            int count
    ) {
    }

    record RecentFailure(
            UUID runScenarioId,
            UUID runId,
            String scenarioCode,
            String scenarioName,
            BigDecimal score,
            String verdict,
            String riskLevel,
            String message,
            OffsetDateTime occurredAt
    ) {
    }

    record BaselineSnapshot(
            UUID runId,
            UUID scorecardId,
            String version,
            BigDecimal score,
            String verdict,
            OffsetDateTime createdAt
    ) {
    }

    record ComparablePackageRow(
            UUID id,
            String name,
            String domainCode,
            String checkType,
            String approvalStatus,
            String qualityGateProfileCode,
            Json attentionPolicy,
            int scenarioCount,
            int executedScenarioCount30d,
            int failed30d,
            BigDecimal averageScore30d,
            String lastRunStatus,
            String lastVerdict,
            OffsetDateTime lastRunAt
    ) {
    }
}
