package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Builder
public record MetricsHubResponse(
        HeaderMetaDto headerMeta,
        ScoreSummaryDto scoreSummary,
        CompareSummaryDto compareSummary,
        List<MetricScoreRowDto> metrics,
        List<ScoringSimulationResponse.HardGateResultDto> hardGateResults,
        List<TopContributorDto> topContributors,
        List<RecommendationResponse> recommendations
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            UUID modelVersionId,
            String dataFreshness
    ) {
    }

    @Builder
    public record ScoreSummaryDto(
            BigDecimal totalScore,
            String verdict,
            boolean persistedScorecard,
            BigDecimal compareScore,
            BigDecimal scoreDelta
    ) {
    }

    @Builder
    public record CompareSummaryDto(
            String mode,
            boolean baselineFound,
            BigDecimal currentScore,
            BigDecimal baselineScore,
            BigDecimal scoreDelta,
            String baselineVerdict
    ) {
    }

    @Builder
    public record MetricScoreRowDto(
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal contribution,
            BigDecimal compareNormalizedScore,
            BigDecimal compareContribution,
            BigDecimal scoreDelta,
            String compareStatus,
            String status,
            boolean hardGate
    ) {
    }

    @Builder
    public record TopContributorDto(
            String metricCode,
            String metricName,
            BigDecimal contribution
    ) {
    }
}
