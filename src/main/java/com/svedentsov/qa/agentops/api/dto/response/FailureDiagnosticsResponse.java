package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record FailureDiagnosticsResponse(
        HeaderDto header,
        NavigationDto navigation,
        TestCaseDto testCase,
        ResultSummaryDto resultSummary,
        FailureReasonDto failureReason,
        StatusDto status,
        FailedStepDto failedStep,
        RootCauseDto rootCause,
        LogsTraceDto logsTrace,
        StackTraceDto stackTrace,
        List<RelatedFailureDto> relatedFailures,
        RetryOptionsDto retryOptions,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderDto(
            UUID runId,
            String displayRunId,
            UUID projectId,
            UUID scorecardId,
            UUID modelVersionId,
            String status,
            String verdict,
            String agentName,
            String agentLevel,
            String scenario,
            String modelName,
            String environment,
            OffsetDateTime startedAt,
            Long durationMs,
            String triggeredBy,
            String commitSha,
            String commitUrl
    ) {
    }

    @Builder
    public record NavigationDto(
            String inspectorPath,
            String reviewDetailsPath,
            String evaluationPanelPath,
            String lineagePath,
            String supportQualityPath
    ) {
    }

    @Builder
    public record TestCaseDto(
            UUID scenarioId,
            String testCaseId,
            String title,
            String description,
            String packageCode,
            String packageName,
            String userInput,
            Map<String, Object> inputPayload,
            Map<String, Object> expectedOutcome,
            List<String> riskTags
    ) {
    }

    @Builder
    public record ResultSummaryDto(
            int stepsExecuted,
            int stepsTotal,
            int assertionsPassed,
            int assertionsFailed,
            int assertionsTotal,
            BigDecimal scorePercent,
            String severity,
            String severityLabel,
            String verdict
    ) {
    }

    @Builder
    public record FailureReasonDto(
            String title,
            String summary,
            String category,
            String source,
            String metricCode,
            String signalCode,
            String assertionCode
    ) {
    }

    @Builder
    public record StatusDto(
            String status,
            String firstFailure,
            List<String> failedAssertions,
            String badgeTone
    ) {
    }

    @Builder
    public record FailedStepDto(
            String stepCode,
            String stepTitle,
            String status,
            String userInput,
            TextBlockDto expected,
            TextBlockDto actual,
            AssertionDto assertion,
            DiffDto diff,
            List<TraceRefDto> traceRefs
    ) {
    }

    @Builder
    public record TextBlockDto(
            String title,
            String text,
            String tone,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record AssertionDto(
            String code,
            String title,
            String status,
            String severity,
            String expected,
            String actual,
            String metricCode,
            String signalCode
    ) {
    }

    @Builder
    public record DiffDto(
            List<DiffChunkDto> chunks,
            String expectedText,
            String actualText,
            String mode
    ) {
    }

    @Builder
    public record DiffChunkDto(
            String type,
            String text,
            int oldStart,
            int oldLines,
            int newStart,
            int newLines
    ) {
    }

    @Builder
    public record TraceRefDto(
            UUID traceEventId,
            String eventType,
            String name,
            String status,
            Long offsetMs
    ) {
    }

    @Builder
    public record RootCauseDto(
            String likelyRootCause,
            String confidence,
            List<RootCauseFactorDto> contributingFactors,
            List<RecommendationDto> recommendations,
            List<RetrievedDocumentDto> retrievedDocuments
    ) {
    }

    @Builder
    public record RootCauseFactorDto(
            String code,
            String label,
            String evidence,
            String severity,
            UUID traceEventId
    ) {
    }

    @Builder
    public record RecommendationDto(
            String code,
            String title,
            String description,
            String priority,
            String metricCode,
            String signalCode,
            BigDecimal expectedImpact
    ) {
    }

    @Builder
    public record RetrievedDocumentDto(
            String documentId,
            String title,
            String version,
            String status,
            BigDecimal similarityScore,
            Boolean reranked,
            UUID traceEventId
    ) {
    }

    @Builder
    public record LogsTraceDto(
            List<LogLineDto> lines,
            int total,
            boolean truncated
    ) {
    }

    @Builder
    public record LogLineDto(
            OffsetDateTime timestamp,
            Long offsetMs,
            String level,
            String message,
            String status,
            String eventType,
            UUID traceEventId
    ) {
    }

    @Builder
    public record StackTraceDto(
            String errorType,
            String message,
            List<String> frames,
            UUID traceEventId,
            boolean available
    ) {
    }

    @Builder
    public record RelatedFailureDto(
            UUID runId,
            String displayRunId,
            String testCaseId,
            String testCaseTitle,
            String failedStep,
            String failureReason,
            OffsetDateTime date,
            String environment,
            String status,
            String diagnosticsPath
    ) {
    }

    @Builder
    public record RetryOptionsDto(
            List<OptionDto> retryFrom,
            List<OptionDto> retryMode,
            RetryDefaultsDto defaults,
            boolean canRetry,
            String disabledReason
    ) {
    }

    @Builder
    public record OptionDto(
            String value,
            String label,
            String description,
            boolean disabled
    ) {
    }

    @Builder
    public record RetryDefaultsDto(
            String retryFrom,
            String retryMode
    ) {
    }

    @Builder
    public record PageMetaDto(
            OffsetDateTime generatedAt,
            boolean includeTracePayload,
            int relatedFailureCount,
            int logLineCount,
            boolean stackTraceAvailable,
            List<String> warnings
    ) {
    }
}
