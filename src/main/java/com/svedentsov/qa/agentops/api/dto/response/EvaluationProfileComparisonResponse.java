package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationProfileComparisonResponse(
        OffsetDateTime generatedAt,
        UUID projectId,
        UUID baselineModelVersionId,
        String environment,
        boolean differencesOnly,
        List<ProfileCardDto> profiles,
        List<SectionDto> sections,
        List<KeyDifferenceDto> keyDifferences,
        RunExampleDto runExample,
        List<ProfileScoreDto> scores,
        RecommendedProfileDto recommendation,
        List<String> warnings
) {

    @Builder
    public record ProfileCardDto(
            UUID modelId,
            UUID modelVersionId,
            String profileCode,
            String name,
            String description,
            String domainCode,
            String version,
            String status,
            boolean baseline,
            boolean selected,
            boolean baseProfile,
            List<String> supportedAgentTypes,
            String tone,
            String icon,
            List<BadgeDto> badges
    ) {
    }

    @Builder
    public record SectionDto(
            String code,
            String title,
            String description,
            List<ComparisonRowDto> rows
    ) {
    }

    @Builder
    public record ComparisonRowDto(
            String code,
            String label,
            String helpText,
            String unit,
            String valueType,
            boolean different,
            boolean important,
            List<CellDto> cells
    ) {
    }

    @Builder
    public record CellDto(
            UUID modelVersionId,
            Object value,
            String displayValue,
            BigDecimal numericValue,
            BigDecimal deltaFromBaseline,
            String deltaDisplayValue,
            String deltaDirection,
            String severity,
            List<BadgeDto> badges,
            String explanation
    ) {
    }

    @Builder
    public record BadgeDto(
            String label,
            String tone
    ) {
    }

    @Builder
    public record KeyDifferenceDto(
            String code,
            String title,
            String description,
            String tone,
            String icon,
            UUID modelVersionId,
            List<String> metricCodes
    ) {
    }

    @Builder
    public record RunExampleDto(
            UUID runId,
            UUID scorecardId,
            String agentName,
            String agentLevel,
            String scenario,
            String scenarioPackage,
            String provider,
            String modelName,
            OffsetDateTime startedAt,
            Long durationMs,
            BigDecimal costUsd,
            List<String> tags,
            String detailsUrl
    ) {
    }

    @Builder
    public record ProfileScoreDto(
            UUID modelVersionId,
            BigDecimal totalScore,
            String verdict,
            String verdictLabel,
            String statusTone,
            BigDecimal confidence,
            List<ScoreChipDto> chips,
            List<HardGateDto> hardGates,
            List<MetricDeltaDto> keyMetricDeltas
    ) {
    }

    @Builder
    public record ScoreChipDto(
            String code,
            String label,
            BigDecimal value,
            String displayValue,
            String tone
    ) {
    }

    @Builder
    public record HardGateDto(
            String code,
            String label,
            boolean passed,
            String action,
            String tone,
            String reason
    ) {
    }

    @Builder
    public record MetricDeltaDto(
            String metricCode,
            String metricName,
            String unit,
            BigDecimal value,
            String displayValue,
            BigDecimal deltaFromBaseline,
            String deltaDisplayValue,
            String deltaDirection
    ) {
    }

    @Builder
    public record RecommendedProfileDto(
            UUID modelVersionId,
            String title,
            String reason,
            List<String> supportingMetricCodes
    ) {
    }
}
