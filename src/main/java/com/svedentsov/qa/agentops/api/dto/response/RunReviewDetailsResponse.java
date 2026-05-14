package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunReviewDetailsResponse(
        HeaderDto header,
        List<TabDto> tabs,
        List<MetricRowDto> metrics,
        ScorePanelDto scorePanel,
        List<TraceEventDto> trace,
        List<ToolCallDto> toolCalls,
        OutputDto output,
        List<EvidenceDto> evidence,
        ReviewerNotesDto reviewerNotes,
        LinkedContextDto linkedContext,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderDto(
            UUID runId,
            String displayRunId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String scenario,
            String modelName,
            String environment,
            OffsetDateTime startedAt,
            Long durationMs,
            BigDecimal costUsd,
            Integer inputTokens,
            Integer outputTokens,
            Integer totalTokens,
            String status,
            String operationalStatus,
            String verdict,
            BigDecimal score,
            BigDecimal confidence
    ) {
    }

    @Builder
    public record TabDto(
            String code,
            String label,
            int count,
            String status
    ) {
    }

    @Builder
    public record MetricRowDto(
            UUID metricResultId,
            String metricCode,
            String metricName,
            String description,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal normalizedScorePercent,
            BigDecimal weightPercent,
            BigDecimal contribution,
            String contributionLabel,
            String thresholdLabel,
            Boolean thresholdPassed,
            String status,
            boolean hardGate,
            Boolean hardGatePassed,
            int evidenceCount,
            List<String> evidenceIds,
            List<String> traceEventIds,
            List<String> signalCodes,
            String reason,
            String provenanceSummary
    ) {
    }

    @Builder
    public record ScorePanelDto(
            BigDecimal score,
            BigDecimal maxScore,
            BigDecimal scorePercent,
            BigDecimal passThreshold,
            String verdict,
            BigDecimal confidence,
            int hardGatesPassed,
            int hardGatesTotal,
            int hardGateViolations,
            List<HardGateViolationDto> hardGateViolationDetails,
            String reviewerDecision,
            String reviewerId,
            OffsetDateTime reviewedAt,
            String reviewerComment,
            BigDecimal reviewerScore,
            String decisionExplanation
    ) {
    }

    @Builder
    public record HardGateViolationDto(
            String metricCode,
            String metricName,
            String thresholdLabel,
            BigDecimal actualValue,
            String status,
            String reason
    ) {
    }

    @Builder
    public record TraceEventDto(
            UUID id,
            UUID parentEventId,
            String eventType,
            String rawEventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            String inputSummary,
            String outputSummary,
            String errorMessage,
            String payloadPreview,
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
            String payloadPreview,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record OutputDto(
            String inputPreview,
            String finalAnswer,
            Map<String, Object> rawInput,
            Map<String, Object> rawOutput,
            List<Map<String, Object>> dialogMessages,
            Map<String, Object> modelUsage
    ) {
    }

    @Builder
    public record EvidenceDto(
            UUID id,
            String artifactType,
            String name,
            String uri,
            String contentHash,
            OffsetDateTime createdAt,
            List<String> metricCodes,
            List<String> signalCodes,
            String metadataPreview,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record ReviewerNotesDto(
            String decision,
            BigDecimal score,
            String comment,
            List<String> flags,
            String reviewerId,
            OffsetDateTime reviewedAt,
            String qualityStatus,
            List<String> usedMetricCodes,
            Map<String, Object> provenance
    ) {
    }

    @Builder
    public record LinkedContextDto(
            UUID runId,
            UUID scorecardId,
            UUID modelVersionId,
            UUID projectId,
            String selectedMetricCode,
            String selectedSignalCode,
            String inspectorPath,
            String lineagePath,
            String evaluationPanelPath
    ) {
    }

    @Builder
    public record PageMetaDto(
            OffsetDateTime generatedAt,
            boolean includeTracePayload,
            int metricCount,
            int traceEventCount,
            int toolCallCount,
            int evidenceCount,
            boolean reviewerInputAvailable
    ) {
    }
}
