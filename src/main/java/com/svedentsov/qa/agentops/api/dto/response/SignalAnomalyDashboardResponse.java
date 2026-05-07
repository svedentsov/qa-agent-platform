package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SignalAnomalyDashboardResponse(
        HeaderMetaDto headerMeta,
        SignalAnomalySummaryDto summary,
        List<SignalAnomalyKpiDto> kpis,
        List<SignalCardDto> signals,
        List<SignalAnomalyRowDto> anomalies,
        SelectedSignalDto selectedSignal,
        SignalAnomalyFiltersDto filters,
        DataQualityDto dataQuality,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderMetaDto(
            Instant generatedAt,
            UUID projectId,
            UUID modelVersionId,
            Instant periodStart,
            Instant periodEnd,
            Instant compareStart,
            Instant compareEnd,
            String selectedSignalCode,
            String dataFreshness
    ) {
    }

    @Builder
    public record SignalAnomalySummaryDto(
            long activeAnomalies,
            long criticalSpikes,
            long driftingSignals,
            long brokenSources,
            BigDecimal confidenceLossPercent,
            String status,
            List<String> statusReasons
    ) {
    }

    @Builder
    public record SignalAnomalyKpiDto(
            String code,
            String title,
            BigDecimal value,
            String formattedValue,
            BigDecimal delta,
            String formattedDelta,
            String trend,
            String status,
            String description
    ) {
    }

    @Builder
    public record SignalCardDto(
            String signalCode,
            String displayName,
            String unit,
            String direction,
            BigDecimal currentValue,
            String formattedCurrentValue,
            BigDecimal baselineValue,
            String formattedBaselineValue,
            BigDecimal expectedMin,
            BigDecimal expectedMax,
            String formattedExpectedRange,
            BigDecimal zScore,
            BigDecimal driftScore,
            String severity,
            String status,
            long sampleCount,
            List<String> affectedMetricCodes,
            List<SeriesPointDto> series,
            List<AnomalyWindowDto> anomalyWindows
    ) {
    }

    @Builder
    public record SeriesPointDto(
            OffsetDateTime timestamp,
            BigDecimal observedValue,
            String formattedObservedValue,
            BigDecimal expectedMin,
            BigDecimal expectedMax,
            boolean anomalous,
            String severity,
            UUID runId
    ) {
    }

    @Builder
    public record AnomalyWindowDto(
            OffsetDateTime startedAt,
            OffsetDateTime endedAt,
            BigDecimal peakValue,
            String formattedPeakValue,
            BigDecimal zScore,
            String severity,
            String status,
            long sampleCount
    ) {
    }

    @Builder
    public record SignalAnomalyRowDto(
            String anomalyId,
            String signalCode,
            String signalName,
            BigDecimal observedValue,
            String formattedObservedValue,
            String expectedRange,
            BigDecimal expectedMin,
            BigDecimal expectedMax,
            BigDecimal zScore,
            BigDecimal driftScore,
            List<AffectedMetricDto> affectedMetrics,
            List<String> affectedAgents,
            String severity,
            String status,
            OffsetDateTime firstDetected,
            OffsetDateTime lastDetected,
            long linkedRunCount,
            Map<String, String> drillDownParams
    ) {
    }

    @Builder
    public record AffectedMetricDto(
            String metricCode,
            String metricName,
            String groupCode,
            String direction,
            String impactLevel
    ) {
    }

    @Builder
    public record SelectedSignalDto(
            String signalCode,
            String displayName,
            String overview,
            List<PossibleCauseDto> possibleCauses,
            List<RelatedRunDto> relatedRuns,
            List<SignalAnomalyRecommendedActionDto> recommendedActions,
            SignalConfidenceRecommendationDto confidenceRecommendation,
            SignalAnomalyDetectionMetadataDto detectionMetadata
    ) {
    }

    @Builder
    public record PossibleCauseDto(
            String code,
            String title,
            String description,
            String evidence,
            BigDecimal confidence
    ) {
    }

    @Builder
    public record RelatedRunDto(
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime startedAt,
            String agentName,
            String agentLevel,
            String environment,
            BigDecimal signalValue,
            String formattedSignalValue,
            BigDecimal score,
            String verdict,
            String anomalyStatus,
            String inspectorPath
    ) {
    }

    @Builder
    public record SignalAnomalyRecommendedActionDto(
            String code,
            String title,
            String description,
            String priority,
            String actionType,
            String rationale,
            Map<String, Object> expectedImpact,
            Map<String, String> linkParams
    ) {
    }

    @Builder
    public record SignalConfidenceRecommendationDto(
            BigDecimal currentConfidence,
            BigDecimal recommendedConfidence,
            BigDecimal confidenceDelta,
            String confidenceLevel,
            String reason,
            List<String> appliedSignals
    ) {
    }

    @Builder
    public record SignalAnomalyDetectionMetadataDto(
            String detectionModel,
            int minimumSampleCount,
            BigDecimal zScoreWarningThreshold,
            BigDecimal zScoreCriticalThreshold,
            BigDecimal ewmaAlpha,
            OffsetDateTime baselineStart,
            OffsetDateTime baselineEnd,
            long baselineSampleCount,
            String dataStatus
    ) {
    }

    @Builder
    public record SignalAnomalyFiltersDto(
            List<String> signalCodes,
            List<String> severities,
            List<String> statuses,
            List<String> agentNames,
            List<String> metricCodes,
            List<String> environments
    ) {
    }

    @Builder
    public record DataQualityDto(
            String status,
            long totalSamples,
            long currentSamples,
            long baselineSamples,
            int insufficientDataSignalCount,
            List<String> notes
    ) {
    }

    @Builder
    public record PageMetaDto(
            int limit,
            int returnedAnomalies,
            int totalAnomalies,
            int relatedRunLimit
    ) {
    }
}
