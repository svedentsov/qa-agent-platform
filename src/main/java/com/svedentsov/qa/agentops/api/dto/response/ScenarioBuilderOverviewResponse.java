package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderOverviewResponse(
        UUID draftId,
        UUID runId,
        ScoreSummaryDto scoreSummary,
        UsageDto usage,
        TimingDto timing,
        BaselineComparisonDto baselineComparison,
        List<CriteriaScoreDto> criteria,
        QualityGateExplanationDto qualityGate,
        List<RiskDto> risks,
        ReadinessDto readiness,
        List<RunHistoryDto> runHistory,
        OffsetDateTime generatedAt
) {

    @Builder
    public record ScoreSummaryDto(
            BigDecimal score,
            BigDecimal maxScore,
            BigDecimal threshold,
            BigDecimal thresholdPercent,
            String status,
            Integer passedCount,
            Integer totalCount,
            Integer failedCount,
            BigDecimal passRate
    ) {
    }

    @Builder
    public record UsageDto(
            long inputTokens,
            long outputTokens,
            long totalTokens,
            BigDecimal costUsd
    ) {
    }

    @Builder
    public record TimingDto(
            BigDecimal averageDurationSeconds,
            BigDecimal totalDurationSeconds,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt
    ) {
    }

    @Builder
    public record BaselineComparisonDto(
            boolean enabled,
            boolean baselineFound,
            UUID baselineId,
            String baselineLabel,
            BigDecimal currentScore,
            BigDecimal baselineScore,
            BigDecimal deltaPercent,
            String status,
            List<MetricDeltaDto> metricDeltas,
            List<SeriesPointDto> series
    ) {
    }

    @Builder
    public record MetricDeltaDto(
            String metricCode,
            String metricName,
            BigDecimal currentScore,
            BigDecimal baselineScore,
            BigDecimal delta,
            String status
    ) {
    }

    @Builder
    public record SeriesPointDto(
            String label,
            BigDecimal current,
            BigDecimal baseline
    ) {
    }

    @Builder
    public record CriteriaScoreDto(
            String code,
            String name,
            String description,
            String metricCode,
            BigDecimal weight,
            BigDecimal threshold,
            BigDecimal score,
            String status,
            Boolean required,
            String explanation
    ) {
    }

    @Builder
    public record QualityGateExplanationDto(
            String status,
            String title,
            String summary,
            List<String> reasons,
            List<String> nextActions
    ) {
    }

    @Builder
    public record RiskDto(
            String code,
            String severity,
            String title,
            String description,
            String actionCode,
            String actionUrl
    ) {
    }

    @Builder
    public record ReadinessDto(
            String status,
            boolean launchEnabled,
            List<ReadinessCheckDto> checks,
            List<String> blockingReasons,
            List<String> warningReasons
    ) {
    }

    @Builder
    public record ReadinessCheckDto(
            String code,
            String label,
            String status,
            String message
    ) {
    }

    @Builder
    public record RunHistoryDto(
            UUID runId,
            String status,
            String verdict,
            BigDecimal score,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            BigDecimal durationSeconds,
            String label
    ) {
    }
}
