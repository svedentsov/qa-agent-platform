package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RuntimeDiagnosticsResponse(
        HeaderDto header,
        List<BreadcrumbDto> breadcrumbs,
        List<TabDto> tabs,
        PlanFactDto planFact,
        KpiGridDto kpis,
        EventPageDto events,
        QualityGateDto qualityGate,
        VerdictExplanationDto verdictExplanation,
        DiagnosticsSummaryDto diagnosticsSummary,
        ChartsDto charts,
        InsightsDto insights,
        RightRailDto rightRail,
        ActionsDto actions,
        PageStateDto pageState
) {

    @Builder
    public record HeaderDto(
            UUID runId,
            String runDisplayName,
            UUID scenarioId,
            String scenarioName,
            UUID projectId,
            String environment,
            String agentVersion,
            String agentName,
            String status,
            String statusLabel,
            String verdict,
            String verdictLabel,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            Long durationMs,
            String durationText,
            String triggeredBy,
            String modelName,
            String modelVersion,
            UUID baselineRunId,
            boolean live
    ) {
    }

    @Builder
    public record BreadcrumbDto(
            String label,
            String path,
            boolean current
    ) {
    }

    @Builder
    public record TabDto(
            String key,
            String label,
            String targetRoute,
            boolean active,
            boolean enabled,
            Integer badgeCount
    ) {
    }

    @Builder
    public record PlanFactDto(
            List<TimelineStepDto> steps,
            List<LegendItemDto> legend,
            boolean expandable,
            boolean expanded,
            Long maxPositiveDeviationMs,
            Long maxNegativeDeviationMs
    ) {
    }

    @Builder
    public record LegendItemDto(
            String key,
            String label,
            String tone
    ) {
    }

    @Builder
    public record TimelineStepDto(
            String stepKey,
            String title,
            int order,
            String plannedLabel,
            String actualLabel,
            OffsetDateTime plannedAt,
            OffsetDateTime actualAt,
            Long plannedDurationMs,
            Long actualDurationMs,
            Long deviationMs,
            String deviationText,
            String status,
            String severity,
            boolean blocking,
            String evidenceId,
            List<String> expectedEventTypes,
            List<String> actualEventTypes,
            List<String> missingEventTypes,
            EventFilterDto eventFilter,
            String inspectorPath
    ) {
    }

    @Builder
    public record KpiGridDto(
            List<KpiCardDto> cards,
            int columnsDesktop,
            int columnsTablet,
            int columnsMobile
    ) {
    }

    @Builder
    public record KpiCardDto(
            String key,
            String title,
            String value,
            String unit,
            String subtitle,
            String expectedText,
            String status,
            String severity,
            String icon,
            BigDecimal numericValue,
            BigDecimal threshold,
            String trend,
            EventFilterDto eventFilter,
            BaselineDeltaDto baselineDelta
    ) {
    }

    @Builder
    public record EventPageDto(
            List<EventRowDto> rows,
            EventFiltersDto filters,
            PaginationDto pagination,
            List<TableColumnDto> columns,
            boolean autoRefreshEnabled,
            OffsetDateTime lastUpdatedAt
    ) {
    }

    @Builder
    public record EventFiltersDto(
            String eventSource,
            String eventType,
            String eventStatus,
            String search,
            String sort,
            List<FilterOptionDto> sources,
            List<FilterOptionDto> eventTypes,
            List<FilterOptionDto> statuses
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
    public record PaginationDto(
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean first,
            boolean last
    ) {
    }

    @Builder
    public record TableColumnDto(
            String key,
            String label,
            String width,
            boolean visible
    ) {
    }

    @Builder
    public record EventRowDto(
            String id,
            OffsetDateTime occurredAt,
            String timeText,
            String stepTitle,
            String source,
            String eventType,
            String payloadStatus,
            String payloadStatusLabel,
            String payloadSummary,
            List<EvidenceLinkDto> evidenceLinks,
            List<String> tags,
            String severity,
            boolean expandable,
            String traceId,
            String spanId,
            String parentSpanId,
            String inspectorPath,
            boolean maskedPayload,
            List<String> redactedFields,
            Map<String, Object> payload
    ) {
    }

    @Builder
    public record EvidenceLinkDto(
            String id,
            String label,
            String href,
            String kind
    ) {
    }

    @Builder
    public record QualityGateDto(
            String status,
            String statusLabel,
            BigDecimal score,
            BigDecimal threshold,
            int rulesPassed,
            int rulesTotal,
            int blockingViolations,
            List<TriggeredRuleDto> triggeredRules
    ) {
    }

    @Builder
    public record VerdictExplanationDto(
            String verdict,
            String verdictLabel,
            String tone,
            String summary,
            List<SummaryItemDto> factors,
            List<String> recommendations
    ) {
    }

    @Builder
    public record DiagnosticsSummaryDto(
            List<SummaryItemDto> items,
            List<String> warnings
    ) {
    }

    @Builder
    public record SummaryItemDto(
            String key,
            String label,
            String value,
            String tone,
            String description
    ) {
    }

    @Builder
    public record ChartsDto(
            ChartDto eventSources,
            ChartDto latencyDistribution,
            ChartDto tokenUsage,
            ChartDto qualityTrend
    ) {
    }

    @Builder
    public record ChartDto(
            String key,
            String title,
            String type,
            List<ChartPointDto> points,
            String emptyReason
    ) {
    }

    @Builder
    public record ChartPointDto(
            String label,
            BigDecimal value,
            String tone,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record InsightsDto(
            DiagnosticInsightDto rootCause,
            List<DiagnosticInsightDto> anomalies,
            List<ActionableRecommendationDto> recommendations,
            List<BaselineDeltaDto> baselineDeltas,
            List<EmptyStateDto> emptyStates
    ) {
    }

    @Builder
    public record DiagnosticInsightDto(
            String code,
            String title,
            String summary,
            String tone,
            String severity,
            String confidence,
            String source,
            String eventId,
            String actionPath
    ) {
    }

    @Builder
    public record ActionableRecommendationDto(
            String code,
            String title,
            String description,
            String priority,
            String tone,
            String expectedImpact,
            EventFilterDto eventFilter,
            String actionPath
    ) {
    }

    @Builder
    public record BaselineDeltaDto(
            String key,
            String label,
            String currentValue,
            String baselineValue,
            BigDecimal deltaValue,
            String deltaText,
            String tone,
            boolean improved
    ) {
    }

    @Builder
    public record EmptyStateDto(
            String key,
            String title,
            String reason,
            String actionLabel,
            String actionPath,
            String tone
    ) {
    }

    @Builder
    public record EventFilterDto(
            String eventSource,
            String eventType,
            String eventStatus,
            String search
    ) {
    }

    @Builder
    public record RightRailDto(
            FinalVerdictDto finalVerdict,
            QualityScoreDto qualityScore,
            List<TriggeredRuleDto> triggeredRules,
            DiagnosticsSummaryDto diagnosticsSummary,
            DiagnosticInsightDto rootCause,
            List<DiagnosticInsightDto> anomalies,
            List<ActionableRecommendationDto> recommendations,
            List<BaselineDeltaDto> baselineDeltas,
            List<ActionDto> primaryActions
    ) {
    }

    @Builder
    public record FinalVerdictDto(
            String verdict,
            String label,
            String tone,
            String summary,
            boolean successful
    ) {
    }

    @Builder
    public record QualityScoreDto(
            BigDecimal value,
            BigDecimal maxValue,
            BigDecimal threshold,
            String tone,
            String label
    ) {
    }

    @Builder
    public record TriggeredRuleDto(
            String code,
            String name,
            String source,
            String severity,
            String status,
            String statusLabel,
            String tone,
            boolean passed,
            boolean blocking,
            Object actualValue,
            Object expectedValue
    ) {
    }

    @Builder
    public record ActionsDto(
            List<ActionDto> primary,
            List<ActionDto> secondary
    ) {
    }

    @Builder
    public record ActionDto(
            String key,
            String label,
            String icon,
            String path,
            boolean enabled,
            String disabledReason,
            String tone
    ) {
    }

    @Builder
    public record PageStateDto(
            OffsetDateTime generatedAt,
            boolean terminal,
            boolean streamRecommended,
            boolean liveMode,
            Integer refreshIntervalMs,
            String sseEndpoint,
            String status,
            String emptyReason,
            List<String> warnings
    ) {
    }
}
