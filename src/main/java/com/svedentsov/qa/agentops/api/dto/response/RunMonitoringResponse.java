package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record RunMonitoringResponse(
        HeaderDto header,
        List<MetaItemDto> metadata,
        List<EventItemDto> eventLog,
        TimelineDto timeline,
        CurrentTaskDto currentTask,
        MetricRailDto metricRail,
        ActionPanelDto actions,
        List<ArtifactLinkDto> artifacts,
        List<DecisionHistoryDto> decisionHistory,
        List<RunComparisonDto> runComparison,
        DiagnosticsDto diagnostics,
        PipelineComparisonDto pipelineComparison,
        PageStateDto pageState
) {

    public boolean terminalSnapshot() {
        return header != null && !header.active();
    }

    @Builder
    public record HeaderDto(
            UUID runId,
            String title,
            String status,
            String statusLabel,
            String tone,
            boolean active,
            OffsetDateTime startedAt,
            OffsetDateTime updatedAt,
            Integer refreshIntervalSeconds,
            boolean stale
    ) {
    }

    @Builder
    public record MetaItemDto(
            String key,
            String label,
            String value,
            String secondary,
            String tone
    ) {
    }

    @Builder
    public record EventItemDto(
            String id,
            OffsetDateTime timestamp,
            String timeLabel,
            String severity,
            String category,
            String title,
            List<String> details,
            String icon,
            String tone
    ) {
    }

    @Builder
    public record TimelineDto(
            List<TimelineSegmentDto> segments,
            List<TimelineTickDto> ticks,
            OffsetDateTime cursorTime,
            List<PipelineStepDto> steps,
            List<PipelineEdgeDto> edges,
            String activeView,
            Integer overallProgressPercent
    ) {
    }

    @Builder
    public record TimelineSegmentDto(
            String id,
            String stepId,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            String tone,
            Integer progressPercent
    ) {
    }

    @Builder
    public record TimelineTickDto(
            OffsetDateTime timestamp,
            String label
    ) {
    }

    @Builder
    public record PipelineStepDto(
            String id,
            Integer order,
            String title,
            String description,
            String status,
            String statusLabel,
            String tone,
            List<StepDetailDto> details,
            Integer progressPercent,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            Long durationMs,
            List<CounterDto> counters,
            boolean active,
            boolean blocked
    ) {
    }

    @Builder
    public record PipelineEdgeDto(
            String id,
            String sourceStepId,
            String targetStepId,
            String tone
    ) {
    }

    @Builder
    public record CounterDto(
            String key,
            String label,
            String value,
            String tone
    ) {
    }

    @Builder
    public record StepDetailDto(
            String label,
            String value,
            String tone
    ) {
    }

    @Builder
    public record CurrentTaskDto(
            String stepId,
            String title,
            String description,
            Integer progressPercent,
            Long processedItems,
            Long totalItems,
            Long estimatedRemainingMs,
            boolean visible
    ) {
    }

    @Builder
    public record MetricRailDto(
            List<MetricTileDto> tiles,
            BaselineComparisonDto baselineComparison,
            List<String> blockers
    ) {
    }

    @Builder
    public record MetricTileDto(
            String key,
            String title,
            String value,
            String unit,
            String delta,
            String deltaLabel,
            String tone,
            String description,
            String sourceLabel,
            OffsetDateTime sourceObservedAt,
            String missingReason,
            String directionLabel,
            List<BigDecimal> sparkline
    ) {
    }

    @Builder
    public record BaselineComparisonDto(
            String title,
            String value,
            String label,
            String delta,
            String tone,
            List<BigDecimal> sparkline,
            String footer,
            String explanation
    ) {
    }

    @Builder
    public record RunComparisonDto(
            String key,
            String label,
            String currentValue,
            String baselineValue,
            String delta,
            String tone,
            String sourceLabel
    ) {
    }

    @Builder
    public record DiagnosticsDto(
            String status,
            String title,
            String summary,
            String tone,
            List<DiagnosticItemDto> findings,
            List<String> recommendedActions
    ) {
    }

    @Builder
    public record DiagnosticItemDto(
            String key,
            String label,
            String value,
            String tone,
            String sourceLabel
    ) {
    }

    @Builder
    public record PipelineComparisonDto(
            Integer plannedSteps,
            Integer observedSteps,
            Integer completedSteps,
            Integer activeSteps,
            Integer blockedSteps,
            Integer missingSteps,
            Integer unexpectedSteps,
            Integer completenessPercent,
            String tone,
            List<PipelineComparisonItemDto> items
    ) {
    }

    @Builder
    public record PipelineComparisonItemDto(
            String key,
            String label,
            String plannedStatus,
            String actualStatus,
            String deltaLabel,
            String tone
    ) {
    }

    @Builder
    public record ActionPanelDto(
            ActionButtonDto pause,
            ActionButtonDto resume,
            ActionButtonDto cancel,
            ActionButtonDto retry,
            ActionButtonDto approve,
            ActionButtonDto reject,
            ActionButtonDto scenarioDraft,
            ActionButtonDto artifacts
    ) {
    }

    @Builder
    public record ActionButtonDto(
            String key,
            String label,
            String icon,
            boolean visible,
            boolean enabled,
            String disabledReason,
            String tone,
            boolean requiresComment,
            String confirmationLabel
    ) {
    }

    @Builder
    public record ArtifactLinkDto(
            String id,
            String name,
            String artifactType,
            String uri,
            String source,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record DecisionHistoryDto(
            String decision,
            String decisionLabel,
            String reviewerId,
            OffsetDateTime reviewedAt,
            String comment,
            BigDecimal score,
            String tone
    ) {
    }

    @Builder
    public record PageStateDto(
            OffsetDateTime generatedAt,
            boolean terminal,
            boolean streamRecommended,
            Long freshnessSeconds,
            String streamMode,
            String emptyReason,
            List<String> warnings
    ) {
    }
}
