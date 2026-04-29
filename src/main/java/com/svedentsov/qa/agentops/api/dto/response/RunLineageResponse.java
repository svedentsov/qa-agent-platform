package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunLineageResponse(
        RunHeaderDto runHeader,
        List<PipelineStageDto> pipelineStages,
        List<LegendItemDto> legend,
        List<LineageEventRowDto> eventRows,
        LineageSummaryDto summary,
        ScoreExplanationDto scoreExplanation,
        SelectedSignalLineageDto selectedSignal,
        List<EvidenceArtifactDto> relatedArtifacts
) {

    @Builder
    public record RunHeaderDto(
            UUID runId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            String status,
            OffsetDateTime startedAt,
            Long durationMs,
            String agentName,
            String agentLevel,
            String scenario,
            String modelName,
            BigDecimal costUsd,
            Integer totalTokens,
            BigDecimal totalScore,
            BigDecimal totalScoreRatio,
            String verdict,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record PipelineStageDto(
            String code,
            String label,
            String description,
            Integer count,
            BigDecimal score,
            String verdict,
            String tone
    ) {
    }

    @Builder
    public record LegendItemDto(
            String code,
            String label,
            String color,
            String description
    ) {
    }

    @Builder
    public record LineageEventRowDto(
            int index,
            UUID eventId,
            OffsetDateTime eventTime,
            String eventType,
            String eventStatus,
            String rawSignalCode,
            Object rawValue,
            String transformationRule,
            String derivedSignalCode,
            BigDecimal derivedValue,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal metricImpact,
            BigDecimal weightImpact,
            BigDecimal verdictImpact,
            UUID evidenceObjectId,
            String evidenceObjectLabel,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record LineageSummaryDto(
            int runEvents,
            int rawSignals,
            int derivedSignals,
            int metrics,
            int groups,
            int artifacts,
            BigDecimal finalScore,
            BigDecimal finalScoreRatio,
            String verdict
    ) {
    }

    @Builder
    public record ScoreExplanationDto(
            BigDecimal totalScore,
            BigDecimal totalScoreRatio,
            String scoreScale,
            String verdict,
            ThresholdsDto thresholds,
            List<ContributionDto> topPositiveDrivers,
            List<ContributionDto> topNegativeDrivers,
            List<GroupBreakdownDto> groupBreakdown,
            int hardGatesPassed,
            int hardGatesTotal,
            String explanation
    ) {
    }

    @Builder
    public record ThresholdsDto(
            BigDecimal pass,
            BigDecimal warn,
            BigDecimal fail
    ) {
    }

    @Builder
    public record ContributionDto(
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal contribution,
            BigDecimal contributionLoss,
            String status
    ) {
    }

    @Builder
    public record GroupBreakdownDto(
            String groupCode,
            String groupName,
            BigDecimal contribution,
            BigDecimal normalizedScore,
            String status
    ) {
    }

    @Builder
    public record SelectedSignalLineageDto(
            String selectedCode,
            String selectedType,
            String label,
            BigDecimal value,
            BigDecimal contribution,
            String status,
            List<ChainStepDto> chain,
            List<EvidenceArtifactDto> artifacts,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record ChainStepDto(
            String type,
            String code,
            String label,
            BigDecimal value,
            String status,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record EvidenceArtifactDto(
            UUID id,
            UUID runId,
            String artifactType,
            String name,
            String uri,
            String contentHash,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {
    }
}
