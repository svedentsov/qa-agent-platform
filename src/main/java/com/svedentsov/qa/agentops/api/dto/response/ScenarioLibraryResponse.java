package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioLibraryResponse(
        HeaderDto header,
        FilterStateDto filters,
        List<FilterOptionDto> levelOptions,
        List<FilterOptionDto> checkTypeOptions,
        List<FilterOptionDto> domainOptions,
        List<FilterOptionDto> agentTypeOptions,
        List<FilterOptionDto> statusOptions,
        List<FilterOptionDto> ownerOptions,
        List<SavedViewDto> savedViews,
        List<QualityProfileDto> qualityProfiles,
        KpiStripDto kpis,
        List<PackageRowDto> packages,
        PackageDetailDto selectedPackage,
        PageDto page
) {

    @Builder
    public record HeaderDto(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            OffsetDateTime generatedAt,
            String title,
            String subtitle
    ) {
    }

    @Builder
    public record FilterStateDto(
            String query,
            String agentLevel,
            String agentType,
            String domain,
            String checkType,
            String status,
            String owner,
            Boolean attentionRequired,
            UUID selectedPackageId,
            String sort,
            String direction,
            int page,
            int pageSize
    ) {
    }

    @Builder
    public record FilterOptionDto(
            String value,
            String label,
            long count
    ) {
    }

    @Builder
    public record KpiStripDto(
            int totalPackages,
            int totalScenarios,
            BigDecimal averageCoverage,
            BigDecimal averageScore,
            int runs30d,
            int failed30d,
            int approvedPackages,
            int reviewPackages,
            BigDecimal totalPackagesDeltaPercent,
            BigDecimal totalScenariosDeltaPercent,
            BigDecimal averageCoverageDelta,
            BigDecimal averageScoreDelta,
            BigDecimal runs30dDeltaPercent,
            BigDecimal failed30dDeltaPercent,
            Boolean failed30dDeltaIsPositive
    ) {
    }

    @Builder
    public record PackageRowDto(
            UUID id,
            String code,
            String name,
            String description,
            String domainCode,
            String checkType,
            String agentType,
            List<String> agentLevels,
            int scenarioCount,
            BigDecimal coverage,
            BigDecimal averageScore,
            BigDecimal lastScore,
            String lastVerdict,
            String lastRunStatus,
            String runStatus,
            UUID lastRunId,
            UUID lastScorecardId,
            OffsetDateTime lastRunAt,
            int runs30d,
            int passed30d,
            int failed30d,
            String lifecycleStatus,
            String approvalStatus,
            String version,
            String owner,
            List<String> tags,
            String icon,
            String color,
            String healthStatus,
            boolean attentionRequired,
            boolean stale,
            String staleReason,
            int attentionReasonCount
    ) {
    }

    @Builder
    public record PackageDetailDto(
            UUID id,
            String code,
            String name,
            String description,
            String domainCode,
            String checkType,
            String agentType,
            List<String> agentLevels,
            String owner,
            String version,
            String lifecycleStatus,
            String approvalStatus,
            String runStatus,
            String healthStatus,
            boolean attentionRequired,
            boolean stale,
            String staleReason,
            UUID lastRunId,
            UUID lastScorecardId,
            SummaryDto summary,
            List<TrendPointDto> trend,
            ScoreDistributionDto scoreDistribution,
            List<ScenarioDto> scenarios,
            List<DatasetDto> datasets,
            BaselineDto baseline,
            List<QualityGateDto> qualityGates,
            QualityPolicyDto qualityPolicy,
            List<AttentionReasonDto> attentionReasons,
            PackageAnalyticsDto analytics,
            List<PackageComparisonDto> comparisons,
            List<PackageVersionDto> versions,
            ApprovalDto approval,
            List<RecentFailureDto> recentFailures,
            List<RecommendationResponse> recommendations,
            QuickActionsDto quickActions,
            List<TabDto> tabs
    ) {
    }

    @Builder
    public record SummaryDto(
            int scenarioCount,
            BigDecimal coverage,
            BigDecimal averageScore,
            BigDecimal lastScore,
            String lastVerdict,
            OffsetDateTime lastRunAt,
            int runs30d,
            int passed30d,
            int failed30d
    ) {
    }

    @Builder
    public record TrendPointDto(
            LocalDate date,
            BigDecimal averageScore,
            BigDecimal passRate,
            int runCount
    ) {
    }

    @Builder
    public record ScoreDistributionDto(
            int total,
            List<ScoreBucketDto> buckets
    ) {
    }

    @Builder
    public record ScoreBucketDto(
            String code,
            String label,
            String color,
            int count,
            BigDecimal percent
    ) {
    }

    @Builder
    public record ScenarioDto(
            UUID id,
            String code,
            String name,
            String description,
            String locale,
            List<String> riskTags,
            String lastStatus,
            BigDecimal lastScore,
            String lastVerdict,
            String riskLevel,
            OffsetDateTime lastRunAt,
            int runCount30d,
            int failedCount30d,
            BigDecimal failureRate30d,
            boolean flaky,
            String inspectorUrl,
            String failureDiagnosticsUrl
    ) {
    }

    @Builder
    public record DatasetDto(
            String code,
            String name,
            String kind,
            String role,
            String version,
            String status,
            Integer records,
            String source,
            OffsetDateTime updatedAt,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record BaselineDto(
            UUID runId,
            UUID scorecardId,
            String version,
            BigDecimal score,
            String verdict,
            OffsetDateTime createdAt,
            boolean configured
    ) {
    }

    @Builder
    public record QualityGateDto(
            String code,
            String label,
            String threshold,
            String actual,
            String status,
            String severity
    ) {
    }

    @Builder
    public record QualityPolicyDto(
            String profileCode,
            BigDecimal scoreMin,
            BigDecimal scoreCriticalMin,
            BigDecimal coverageMin,
            int maxFailed30d,
            int failedWarningMin,
            int failedCriticalMin,
            boolean requireApproval,
            int staleAfterDays,
            int reviewSlaHours
    ) {
    }

    @Builder
    public record AttentionReasonDto(
            String code,
            String label,
            String severity,
            String actual,
            String threshold,
            String recommendation
    ) {
    }

    @Builder
    public record PackageAnalyticsDto(
            int flakyScenarioCount,
            int recommendedScenarioCount,
            boolean baselineOutdated,
            boolean stale,
            String staleReason,
            String qualityGateProposal,
            BigDecimal qualityGateProposalScoreMin,
            BigDecimal qualityGateProposalCoverageMin
    ) {
    }

    @Builder
    public record PackageComparisonDto(
            UUID packageId,
            String packageName,
            String domainCode,
            BigDecimal averageScore,
            BigDecimal coverage,
            int failed30d,
            String healthStatus
    ) {
    }

    @Builder
    public record PackageVersionDto(
            UUID id,
            String version,
            String changeType,
            String actor,
            String summary,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record ApprovalDto(
            String status,
            String lifecycleStatus,
            String reasonCode,
            String requestedBy,
            OffsetDateTime requestedAt,
            String approvedBy,
            OffsetDateTime approvedAt,
            OffsetDateTime slaDueAt,
            boolean overdue,
            List<ApprovalEventDto> events
    ) {
    }

    @Builder
    public record ApprovalEventDto(
            UUID id,
            String fromStatus,
            String toStatus,
            String lifecycleStatus,
            String actor,
            String comment,
            String reasonCode,
            OffsetDateTime slaDueAt,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record RecentFailureDto(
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

    @Builder
    public record QuickActionsDto(
            boolean canRun,
            boolean canCopy,
            boolean canRequestApproval,
            boolean canApprove,
            boolean canCompareBaseline,
            String runUrl,
            String monitoringUrl,
            String inspectorUrl,
            String failureDiagnosticsUrl,
            String baselineUrl
    ) {
    }

    @Builder
    public record TabDto(
            String code,
            String label,
            int count
    ) {
    }

    @Builder
    public record PageDto(
            int page,
            int pageSize,
            int totalItems,
            int totalPages
    ) {
    }

    @Builder
    public record SavedViewDto(
            UUID id,
            String name,
            String description,
            Map<String, Object> filters,
            boolean shared,
            String owner,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record QualityProfileDto(
            String code,
            String label,
            BigDecimal scoreMin,
            BigDecimal scoreCriticalMin,
            BigDecimal coverageMin,
            int maxFailed30d,
            int failedWarningMin,
            int failedCriticalMin,
            boolean requireApproval
    ) {
    }
}
