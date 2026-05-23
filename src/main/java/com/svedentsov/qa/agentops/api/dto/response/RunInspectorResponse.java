package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunInspectorResponse(
        RunHeaderDto runHeader,
        List<TabSummaryDto> tabs,
        List<SignalValueDto> rawSignals,
        List<SignalValueDto> derivedSignals,
        List<TraceEventDto> traceEvents,
        List<ToolCallDto> toolCalls,
        List<EvidenceDto> evidence,
        List<MetricImpactDto> metricsImpact,
        List<ExtractedSignalRowDto> extractedSignals,
        ScoreSummaryDto scoreSummary,
        List<RunAnomalyDto> anomalies,
        List<SuspiciousValueDto> suspiciousValues,
        List<MissingSignalDto> missingSignals,
        List<TriggeredCheckDto> triggeredChecks,
        ScoreImpactDto scoreImpact,
        ConfidenceImpactDto confidenceImpact,
        List<RunRecommendationDto> recommendations,
        SignalQualityCheckResponse signalQualityCheck,
        SelectedContextDto selectedContext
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
            String environment,
            UUID scenarioBuilderDraftId,
            String scenarioBuilderUrl,
            BigDecimal costUsd,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            BigDecimal totalScore,
            BigDecimal adjustedScore,
            BigDecimal confidence,
            String verdict,
            String operationalStatus,
            OffsetDateTime calculatedAt
    ) {
    }

    @Builder
    public record TabSummaryDto(
            String code,
            String label,
            int count,
            String status
    ) {
    }

    @Builder
    public record SignalValueDto(
            UUID id,
            String code,
            String displayName,
            String signalType,
            Object value,
            BigDecimal numericValue,
            String unit,
            String source,
            OffsetDateTime observedAt,
            String qualityStatus,
            List<String> usedMetricCodes,
            String formula,
            Map<String, Object> qualityThresholds,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record TraceEventDto(
            UUID id,
            UUID parentEventId,
            String traceId,
            String spanId,
            String parentSpanId,
            String spanKind,
            UUID scorecardId,
            UUID scenarioId,
            UUID modelVersionId,
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            String agentName,
            String provider,
            String modelName,
            String promptVersionId,
            String toolName,
            Integer inputTokens,
            Integer outputTokens,
            BigDecimal costUsd,
            String errorType,
            String decisionReason,
            Map<String, Object> stateDelta,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record ToolCallDto(
            UUID id,
            String name,
            String status,
            OffsetDateTime startedAt,
            Long offsetMs,
            Long durationMs,
            String inputSummary,
            String outputSummary,
            String errorMessage,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record EvidenceDto(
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

    @Builder
    public record MetricImpactDto(
            UUID metricResultId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal contribution,
            String status,
            String missingDataReason,
            List<String> signalCodes,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record ExtractedSignalRowDto(
            UUID id,
            String signalCode,
            String displayName,
            Object rawValue,
            String rawValuePreview,
            String unit,
            String sourceEvent,
            UUID sourceTraceEventId,
            String extractionRule,
            BigDecimal quality,
            String qualityStatus,
            List<String> usedMetricCodes,
            String usedMetricLabel,
            BigDecimal contribution,
            String contributionLabel,
            Map<String, Object> payload,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record ScoreSummaryDto(
            BigDecimal totalScore,
            BigDecimal adjustedScore,
            BigDecimal confidence,
            String verdict,
            String operationalStatus,
            List<ScoreGroupDto> groups
    ) {
    }

    @Builder
    public record ScoreGroupDto(
            String code,
            String label,
            BigDecimal value,
            BigDecimal maxValue,
            BigDecimal normalizedScore,
            BigDecimal contribution
    ) {
    }

    @Builder
    public record RunAnomalyDto(
            String code,
            String title,
            String signalCode,
            String metricCode,
            String severity,
            BigDecimal actualValue,
            BigDecimal thresholdValue,
            BigDecimal baselineValue,
            BigDecimal scoreImpact,
            BigDecimal confidenceImpact,
            String explanation
    ) {
    }

    @Builder
    public record SuspiciousValueDto(
            String signalCode,
            String displayName,
            Object value,
            String unit,
            String severity,
            String label,
            BigDecimal threshold,
            BigDecimal baseline,
            String reason,
            UUID traceEventId
    ) {
    }

    @Builder
    public record MissingSignalDto(
            String signalCode,
            String displayName,
            String source,
            String expectedFrequency,
            BigDecimal scoreImpact,
            BigDecimal confidenceImpact,
            boolean delayed,
            String reason,
            String recommendation
    ) {
    }

    @Builder
    public record TriggeredCheckDto(
            String code,
            String name,
            String source,
            String severity,
            String status,
            String badgeLabel,
            String description,
            String signalCode,
            String metricCode,
            Object actualValue,
            Object expectedValue,
            BigDecimal scoreImpact,
            UUID checkId,
            UUID ruleId
    ) {
    }

    @Builder
    public record ScoreImpactDto(
            BigDecimal baseScore,
            BigDecimal anomalyPenalty,
            BigDecimal missingSignalPenalty,
            BigDecimal adjustedScore,
            String formula,
            List<ImpactItemDto> items
    ) {
    }

    @Builder
    public record ConfidenceImpactDto(
            BigDecimal baseConfidence,
            BigDecimal anomalyPenalty,
            BigDecimal missingSignalPenalty,
            BigDecimal finalConfidence,
            String formula
    ) {
    }

    @Builder
    public record ImpactItemDto(
            String code,
            String label,
            BigDecimal value,
            String tone
    ) {
    }

    @Builder
    public record RunRecommendationDto(
            String code,
            String title,
            String description,
            String priority,
            String signalCode,
            String metricCode,
            UUID traceEventId,
            BigDecimal expectedImpact
    ) {
    }

    @Builder
    public record SelectedContextDto(
            String selectedSignalCode,
            String selectedMetricCode,
            SignalValueDto signal,
            MetricImpactDto metric,
            List<TraceEventDto> traceEvents,
            List<EvidenceDto> evidence,
            List<String> notes
    ) {
    }
}
